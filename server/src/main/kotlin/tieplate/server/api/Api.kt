package tieplate.server.api

import io.ktor.http.ContentDisposition
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.bearer
import io.ktor.server.auth.principal
import io.ktor.server.http.content.staticResources
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.plugins.compression.Compression
import io.ktor.server.plugins.compression.gzip
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.defaultheaders.DefaultHeaders
import io.ktor.server.plugins.origin
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.header
import io.ktor.server.request.path
import io.ktor.server.request.receive
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import io.ktor.utils.io.readRemaining
import kotlinx.io.readByteArray
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.slf4j.event.Level
import tieplate.core.api.ErrorDto
import tieplate.core.api.LoginRequest
import tieplate.core.api.LoginResponse
import tieplate.core.api.PhotoReceipt
import tieplate.core.api.PushRequest
import tieplate.core.api.RecordsPage
import tieplate.core.api.RegisterKeyRequest
import tieplate.core.api.RegisterKeyResponse
import tieplate.core.api.Role
import tieplate.core.api.UserDto
import tieplate.core.ledger.Ed25519
import tieplate.core.ledger.Hashing
import tieplate.core.ledger.Records
import tieplate.core.part213.DefectCatalog
import tieplate.core.record.RecordKind
import tieplate.server.BuildInfo
import tieplate.server.ServerConfig
import tieplate.server.db.BadRequestException
import tieplate.server.db.ConflictException
import tieplate.server.db.Db
import tieplate.server.db.ForbiddenException
import tieplate.server.db.Keys
import tieplate.server.db.NotFoundException
import tieplate.server.db.Railroads
import tieplate.server.db.Reference
import tieplate.server.db.Tokens
import tieplate.server.db.User
import tieplate.server.db.Users
import tieplate.server.export.Reports
import tieplate.server.service.Compliance
import tieplate.server.service.LedgerService
import tieplate.server.service.StateService
import java.time.Clock
import java.time.LocalDate
import java.util.UUID

class AppDeps(
    val config: ServerConfig,
    val db: Db,
    val clock: Clock,
) {
    val ledger = LedgerService(db, clock)
    val state = StateService(db, ledger, clock)
    val limiter = LoginLimiter(clock)
}

data class UserPrincipal(
    val user: User,
    val token: String,
)

val apiJson =
    Json {
        encodeDefaults = true
        explicitNulls = false
        ignoreUnknownKeys = true
    }

fun Application.tieplate(deps: AppDeps) {
    install(DefaultHeaders) {
        header("X-Content-Type-Options", "nosniff")
        header("X-Frame-Options", "DENY")
        header("Referrer-Policy", "no-referrer")
        header(
            "Content-Security-Policy",
            "default-src 'self'; img-src 'self' data: blob: https:; style-src 'self' 'unsafe-inline'; script-src 'self'; " +
                "connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'self'",
        )
    }
    install(Compression) { gzip() }
    install(CallLogging) {
        level = Level.INFO
        filter { it.request.path().startsWith("/api") }
    }
    install(ContentNegotiation) { json(apiJson) }
    install(StatusPages) {
        exception<BadRequestException> { call, e -> call.respond(HttpStatusCode.BadRequest, ErrorDto(e.message ?: "Bad request")) }
        exception<IllegalArgumentException> { call, e -> call.respond(HttpStatusCode.BadRequest, ErrorDto(e.message ?: "Bad request")) }
        exception<io.ktor.server.plugins.BadRequestException> { call, e ->
            call.respond(HttpStatusCode.BadRequest, ErrorDto(e.cause?.message ?: e.message ?: "Bad request"))
        }
        exception<NotFoundException> { call, e -> call.respond(HttpStatusCode.NotFound, ErrorDto(e.message ?: "Not found")) }
        exception<ForbiddenException> { call, e -> call.respond(HttpStatusCode.Forbidden, ErrorDto(e.message ?: "Forbidden")) }
        exception<ConflictException> { call, e -> call.respond(HttpStatusCode.Conflict, ErrorDto(e.message ?: "Conflict")) }
        exception<Throwable> { call, e ->
            call.application.environment.log
                .error("Unhandled error on ${call.request.path()}", e)
            call.respond(HttpStatusCode.InternalServerError, ErrorDto("Internal error"))
        }
    }
    install(Authentication) {
        bearer("api") {
            authenticate { cred ->
                deps.db.tx { Tokens.authenticate(this, cred.token, deps.clock.instant()) }?.let { UserPrincipal(it, cred.token) }
            }
        }
    }
    routing {
        get("/healthz") {
            deps.db.tx { one("SELECT 1") { 1 } }
            call.respondText("ok")
        }
        route("/api/v1") {
            get("/version") {
                call.respond(VersionDto("Tieplate", BuildInfo.version, BuildInfo.buildNumber, BuildInfo.commit, DefectCatalog.VERSION))
            }
            get("/web-config") {
                call.respond(WebConfig(deps.config.tileUrl, deps.config.tileAttribution, BuildInfo.display, deps.config.demo))
            }
            post("/auth/login") { login(deps) }
            authenticate("api") {
                apiRoutes(deps)
            }
        }
        staticResources("/", "web")
    }
}

private suspend fun io.ktor.server.routing.RoutingContext.login(deps: AppDeps) {
    val req = call.receive<LoginRequest>()
    val key = "${req.username.trim().lowercase()}|${call.request.origin.remoteHost}"
    if (deps.limiter.blocked(key)) {
        call.respond(HttpStatusCode.TooManyRequests, ErrorDto("Too many failed sign-ins. Try again in 15 minutes."))
        return
    }
    val result =
        deps.db.tx {
            Users.authenticate(this, req.username, req.password)?.let { user ->
                val (token, expires) = Tokens.issue(this, user.id, deps.config.tokenTtlHours, deps.clock.instant())
                LoginResponse(token, Records.timestamp(expires), userDto(this, user))
            }
        }
    if (result == null) {
        deps.limiter.failed(key)
        call.respond(HttpStatusCode.Unauthorized, ErrorDto("Wrong username or password"))
    } else {
        deps.limiter.succeeded(key)
        call.respond(result)
    }
}

private fun userDto(
    tx: tieplate.server.db.Tx,
    u: User,
) = UserDto(
    u.id.toString(),
    u.username,
    u.displayName,
    u.role,
    u.qualification,
    u.railroadId.toString(),
    Railroads.get(tx, u.railroadId)?.name ?: "",
)

private fun ApplicationCall.user(): User = principal<UserPrincipal>()!!.user

private fun ApplicationCall.requireRole(vararg roles: Role): User {
    val u = user()
    if (u.role !in roles) throw ForbiddenException("This needs the ${roles.joinToString(" or ") { it.name.lowercase() }} role")
    return u
}

private fun ApplicationCall.dateParam(name: String): LocalDate? =
    request.queryParameters[name]?.takeIf { it.isNotBlank() }?.let {
        runCatching { LocalDate.parse(it) }.getOrElse { throw BadRequestException("$name must be yyyy-MM-dd") }
    }

private fun ApplicationCall.uuidParam(name: String): UUID =
    parameters[name]?.let { runCatching { UUID.fromString(it) }.getOrNull() } ?: throw BadRequestException("$name must be a UUID")

private fun Route.apiRoutes(deps: AppDeps) {
    post("/auth/logout") {
        val p = call.principal<UserPrincipal>()!!
        deps.db.tx { Tokens.revoke(this, p.token) }
        call.respond(HttpStatusCode.NoContent)
    }
    get("/me") { call.respond(deps.db.tx { userDto(this, call.user()) }) }

    post("/keys") {
        val req = call.receive<RegisterKeyRequest>()
        if (req.deviceId.isBlank() || req.deviceId.length > 100) throw BadRequestException("deviceId is required")
        val pub = runCatching { Ed25519.decode(req.publicKey) }.getOrElse { throw BadRequestException("publicKey must be base64") }
        val key = deps.db.tx { Keys.register(this, call.user().id, req.deviceId, pub) }
        call.respond(RegisterKeyResponse(key.keyId, key.deviceId, Records.timestamp(key.registeredAt)))
    }

    get("/reference") { call.respond(deps.state.reference(call.user().railroadId)) }
    get("/catalog") {
        call.respond(
            DefectCatalog.all.map {
                mapOf("code" to it.code, "title" to it.title, "cfr" to it.cfr, "group" to it.group.label, "description" to it.description)
            },
        )
    }

    recordRoutes(deps)
    get("/state") { call.respond(deps.state.state(call.user().railroadId)) }
    get("/map") { call.respond<JsonObject>(deps.state.map(call.user().railroadId)) }
    get("/inspections") {
        call.respond(deps.state.inspections(call.user().railroadId, call.dateParam("from"), call.dateParam("to")))
    }
    get("/ledger/verify") { call.respond(deps.ledger.verify(call.user().railroadId)) }

    photoRoutes(deps)
    exportRoutes(deps)
    adminRoutes(deps)
}

private fun Route.recordRoutes(deps: AppDeps) {
    route("/records") {
        post {
            val req = call.receive<PushRequest>()
            if (req.records.size > 500) throw BadRequestException("At most 500 records per request")
            val result = deps.ledger.push(call.user(), req.records)
            call.respond(if (result.error == null) HttpStatusCode.OK else HttpStatusCode.Conflict, result)
        }
        get {
            val after = call.request.queryParameters["after"]?.toLongOrNull() ?: 0
            val limit = call.request.queryParameters["limit"]?.toIntOrNull() ?: 500
            val page = deps.ledger.recordsAfter(call.user().railroadId, after, limit + 1)
            val shown = page.take(limit)
            call.respond(RecordsPage(shown, shown.lastOrNull()?.seq ?: after, page.size > limit))
        }
        get("/{id}") {
            val u = call.user()
            val id = call.uuidParam("id")
            val all = deps.ledger.all(u.railroadId)
            val s = all.firstOrNull { it.record.recordId == id.toString() } ?: throw NotFoundException("Record $id")
            val key = deps.db.tx { Keys.find(this, s.record.keyId) }
            val amendments = all.filter { it.record.kind == RecordKind.AMENDMENT && Records.amendmentOf(it.record).amendsRecordId == s.record.recordId }
            val remediations =
                all.filter {
                    it.record.kind == RecordKind.REMEDIATION && Records.remediationOf(it.record).inspectionRecordId == s.record.recordId
                }
            val notes = if (s.record.kind == RecordKind.INSPECTION) Compliance.notes(s.record, Records.inspectionOf(s.record)) else emptyList()
            call.respond(RecordDetail(s, Records.verify(s.record, key?.publicKey), notes, amendments, remediations))
        }
    }
}

private fun Route.photoRoutes(deps: AppDeps) {
    route("/photos/{sha}") {
        put {
            val sha = call.parameters["sha"]!!.lowercase()
            if (!Hashing.isSha256Hex(sha)) throw BadRequestException("Photo id must be a SHA-256 hex digest")
            val mime = call.request.header(HttpHeaders.ContentType)?.substringBefore(';') ?: "image/jpeg"
            if (mime !in setOf("image/jpeg", "image/png", "image/webp")) throw BadRequestException("Photos must be JPEG, PNG or WebP")
            val bytes = call.receiveChannel().readRemaining(deps.config.maxPhotoBytes.toLong() + 1).readByteArray()
            if (bytes.size > deps.config.maxPhotoBytes) throw BadRequestException("Photo is larger than ${deps.config.maxPhotoBytes} bytes")
            if (Hashing.sha256Hex(bytes) != sha) throw BadRequestException("Photo bytes do not match their SHA-256")
            val stored =
                deps.db.tx {
                    if (one("SELECT 1 FROM photo WHERE sha256 = ?", sha) { 1 } != null) {
                        false
                    } else {
                        update("INSERT INTO photo (sha256, mime_type, bytes, uploaded_by) VALUES (?, ?, ?, ?)", sha, mime, bytes, call.user().id)
                        true
                    }
                }
            call.respond(PhotoReceipt(sha, bytes.size, stored))
        }
        get {
            val sha = call.parameters["sha"]!!.lowercase()
            val photo =
                deps.db.tx { one("SELECT mime_type, bytes FROM photo WHERE sha256 = ?", sha) { it.getString(1) to it.getBytes(2) } }
                    ?: throw NotFoundException("Photo $sha")
            call.response.header(HttpHeaders.CacheControl, "private, max-age=31536000, immutable")
            call.respondBytes(photo.second, ContentType.parse(photo.first))
        }
    }
}

private fun Route.exportRoutes(deps: AppDeps) {
    route("/exports") {
        get("/inspections.csv") { csv(deps, "inspections") { it.inspectionsCsv(call.dateParam("from"), call.dateParam("to")) } }
        get("/defects.csv") { csv(deps, "defects") { it.defectsCsv(call.dateParam("from"), call.dateParam("to")) } }
        get("/audit.pdf") {
            val u = call.user()
            val ref = deps.state.reference(u.railroadId)
            val today = deps.state.today(ref)
            val to = call.dateParam("to") ?: today
            val from = call.dateParam("from") ?: to.minusDays(30)
            if (from.isAfter(to)) throw BadRequestException("from is after to")
            val bytes = reports(deps, u).auditPdf(from, to, deps.ledger.verify(u.railroadId), today)
            call.attachment("${ref.railroad.reportingMark.lowercase()}-inspections-$from-to-$to.pdf")
            call.respondBytes(bytes, ContentType.Application.Pdf)
        }
        get("/records/{id}.pdf") {
            val u = call.user()
            val id = call.uuidParam("id").toString()
            val r = reports(deps, u)
            val bytes = runCatching { r.recordPdf(id, deps.ledger.verify(u.railroadId)) }.getOrElse { throw NotFoundException("Inspection record $id") }
            call.attachment("inspection-$id.pdf")
            call.respondBytes(bytes, ContentType.Application.Pdf)
        }
    }
}

private fun Route.adminRoutes(deps: AppDeps) {
    route("/admin") {
        get("/users") {
            val u = call.requireRole(Role.ADMIN, Role.ROADMASTER)
            call.respond(deps.db.tx { Users.byRailroad(this, u.railroadId).map { userDto(this, it) } })
        }
        post("/users") {
            val u = call.requireRole(Role.ADMIN)
            val req = call.receive<CreateUserRequest>()
            val created =
                deps.db.tx {
                    Users
                        .create(this, u.railroadId, req.username.trim().lowercase(), req.displayName.trim(), req.role, req.password, req.qualification)
                        .let { userDto(this, it) }
                }
            call.respond(HttpStatusCode.Created, created)
        }
        post("/users/{id}/deactivate") {
            val u = call.requireRole(Role.ADMIN)
            val id = call.uuidParam("id")
            deps.db.tx {
                val target = Users.byId(this, id)?.takeIf { it.railroadId == u.railroadId } ?: throw NotFoundException("User $id")
                Users.setActive(this, target.id, false)
            }
            call.respond(HttpStatusCode.NoContent)
        }
        post("/keys/{keyId}/revoke") {
            val u = call.requireRole(Role.ADMIN)
            val keyId = call.parameters["keyId"]!!
            deps.db.tx {
                val k = Keys.find(this, keyId) ?: throw NotFoundException("Key $keyId")
                val owner = Users.byId(this, k.userId)
                if (owner?.railroadId != u.railroadId) throw NotFoundException("Key $keyId")
                Keys.revoke(this, keyId)
            }
            call.respond(HttpStatusCode.NoContent)
        }
        put("/reference") {
            val u = call.requireRole(Role.ADMIN)
            val req = call.receive<ReferenceUpdate>()
            deps.db.tx { Reference.save(this, u.railroadId, req.lines, req.segments) }
            call.respond(deps.state.reference(u.railroadId))
        }
    }
}

private fun reports(
    deps: AppDeps,
    u: User,
): Reports {
    val ref = deps.state.reference(u.railroadId)
    return Reports(ref, deps.ledger.all(u.railroadId), "${u.displayName} (${u.username})", deps.clock.instant())
}

private suspend fun io.ktor.server.routing.RoutingContext.csv(
    deps: AppDeps,
    name: String,
    make: (Reports) -> String,
) {
    val u = call.user()
    val text = make(reports(deps, u))
    call.attachment("${deps.state.reference(u.railroadId).railroad.reportingMark.lowercase()}-$name.csv")
    // A UTF-8 byte order mark lets spreadsheet programs read accented names correctly.
    call.respondBytes(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + text.toByteArray(), ContentType.Text.CSV.withParameter("charset", "utf-8"))
}

private fun ApplicationCall.attachment(filename: String) {
    response.header(
        HttpHeaders.ContentDisposition,
        ContentDisposition.Attachment.withParameter(ContentDisposition.Parameters.FileName, filename).toString(),
    )
}
