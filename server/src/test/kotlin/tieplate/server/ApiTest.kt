package tieplate.server

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.TestInstance
import tieplate.core.api.LoginResponse
import tieplate.core.api.PushRequest
import tieplate.core.api.PushResult
import tieplate.core.api.RegisterKeyResponse
import tieplate.core.demo.DemoRailroad
import tieplate.core.ledger.DeviceChain
import tieplate.core.ledger.Ed25519
import tieplate.core.ledger.Hashing
import tieplate.core.ledger.Records
import tieplate.core.ledger.SignedRecord
import tieplate.core.ledger.SigningKey
import tieplate.core.part213.AdviceRequest
import tieplate.core.part213.DefectCatalog
import tieplate.core.part213.RemedialAdvisor
import tieplate.core.part213.RemedialType
import tieplate.core.part213.TrackClass
import tieplate.core.part213.TrackType
import tieplate.core.record.AmendmentChange
import tieplate.core.record.AmendmentPayload
import tieplate.core.record.DeviationFactory
import tieplate.core.record.InspectionMethod
import tieplate.core.record.InspectionPayload
import tieplate.core.record.InspectionType
import tieplate.core.record.Person
import tieplate.core.record.RecordKind
import tieplate.core.record.RemediationPayload
import tieplate.core.units.Sixteenths
import tieplate.server.api.AppDeps
import tieplate.server.api.RecordDetail
import tieplate.server.api.apiJson
import tieplate.server.api.tieplate
import tieplate.server.db.Db
import tieplate.server.demo.DemoSeeder
import tieplate.server.service.LedgerReport
import tieplate.server.service.RailroadState
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ApiTest {
    private lateinit var db: Db
    private lateinit var name: String
    private val now = Instant.parse("2026-12-16T18:00:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)

    @BeforeAll
    fun setUp() {
        TestDb.create().let { (d, n) ->
            db = d
            name = n
        }
        DemoSeeder.seedIfEmpty(db, clock)
    }

    @AfterAll
    fun tearDown() = TestDb.drop(db, name)

    private fun ApplicationTestBuilder.app(): HttpClient {
        application { tieplate(AppDeps(TestDb.config(name).copy(demo = true), db, clock)) }
        return createClient { install(ContentNegotiation) { json(apiJson) } }
    }

    private suspend fun HttpClient.login(
        user: String,
        password: String = DemoSeeder.PASSWORD,
    ): HttpResponse =
        post("/api/v1/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(mapOf("username" to user, "password" to password))
        }

    private suspend fun HttpClient.token(user: String) = login(user).body<LoginResponse>()

    private suspend fun HttpClient.push(
        token: String,
        vararg records: SignedRecord,
    ) = post("/api/v1/records") {
        bearerAuth(token)
        contentType(ContentType.Application.Json)
        setBody(PushRequest(records.toList()))
    }

    private fun inspection(
        person: Person,
        id: String = UUID.randomUUID().toString(),
    ): InspectionPayload {
        val d = DefectCatalog["WARP"]
        val v = Sixteenths.parse("2 3/8")!!.value.toLong()
        val option = RemedialAdvisor.advise(AdviceRequest(d, TrackClass.CLASS_2, v)).options.first { it.type == RemedialType.SLOW_ORDER }
        return InspectionPayload(
            id = id,
            railroadId = DemoRailroad.RAILROAD_ID,
            lineId = DemoRailroad.BLUFF_LINE_ID,
            lineName = "Bluff Subdivision",
            trackName = "Main",
            trackType = TrackType.MAIN,
            trackClass = TrackClass.CLASS_2,
            segmentIds = listOf("bluff-03", "bluff-04"),
            type = InspectionType.TRACK,
            method = InspectionMethod.HI_RAIL,
            tracksTraversed = listOf("Main"),
            date = "2026-12-16",
            timezone = "America/Chicago",
            startedAt = "2026-12-16T15:00:00Z",
            completedAt = "2026-12-16T16:10:00Z",
            fromMp = 11_600,
            toMp = 20_125,
            inspector = person,
            deviations = listOf(DeviationFactory.create(d, TrackClass.CLASS_2, 13_210, option, v, "2⅜″")),
            catalogVersion = DefectCatalog.VERSION,
            appVersion = "test",
        )
    }

    @Test
    fun `sign in, register a key, upload, amend and close a defect`() =
        testApplication {
            val client = app()
            assertEquals(HttpStatusCode.Unauthorized, client.login("demo.inspector", "wrong-password-123").status)
            val session = client.token("demo.inspector")
            val me = Person(session.user.id, session.user.displayName, session.user.qualification)
            assertEquals("Sam Ortega", me.name)

            val key = SigningKey.generate()
            val deviceId = "test-device-" + UUID.randomUUID()
            val reg =
                client
                    .post("/api/v1/keys") {
                        bearerAuth(session.token)
                        contentType(ContentType.Application.Json)
                        setBody(mapOf("deviceId" to deviceId, "publicKey" to Ed25519.encode(key.publicKey)))
                    }.body<RegisterKeyResponse>()
            assertEquals(key.keyId, reg.keyId)

            var chain = DeviceChain(deviceId)
            val payload = inspection(me)
            val (rec, c1) =
                Records.seal(
                    RecordKind.INSPECTION,
                    payload.id,
                    DemoRailroad.RAILROAD_ID,
                    me,
                    key,
                    chain,
                    Records.inspection(payload),
                    Instant.parse("2026-12-16T16:15:00Z"),
                )
            chain = c1

            val first = client.push(session.token, rec)
            assertEquals(HttpStatusCode.OK, first.status, first.bodyAsText())
            val receipt = first.body<PushResult>().receipts.single()
            assertFalse(receipt.duplicate)
            assertEquals(emptyList(), receipt.warnings)

            // Uploading the same record again is harmless.
            assertTrue(
                client
                    .push(session.token, rec)
                    .body<PushResult>()
                    .receipts
                    .single()
                    .duplicate,
            )

            // A forged copy with the same id is refused.
            val forged = rec.copy(payload = Records.inspection(payload.copy(remarks = "changed")))
            assertEquals(HttpStatusCode.Conflict, client.push(session.token, forged).status)

            // The roadmaster cannot upload a record signed as someone else.
            val roadmaster = client.token("demo.roadmaster")
            assertEquals(HttpStatusCode.Conflict, client.push(roadmaster.token, rec.copy(recordId = UUID.randomUUID().toString())).status)

            // Skipping a sequence number on the device is refused.
            val later = inspection(me)
            val (skipped, _) =
                Records.seal(
                    RecordKind.INSPECTION,
                    later.id,
                    DemoRailroad.RAILROAD_ID,
                    me,
                    key,
                    chain.copy(lastSeq = chain.lastSeq + 1),
                    Records.inspection(later),
                    Instant.parse("2026-12-16T16:20:00Z"),
                )
            val gap = client.push(session.token, skipped)
            assertEquals(HttpStatusCode.Conflict, gap.status)
            assertTrue("Out of order" in gap.body<PushResult>().error!!)

            // Amend: stored apart from the original record.
            val amendment =
                AmendmentPayload(
                    UUID.randomUUID().toString(),
                    rec.recordId,
                    rec.recordHash,
                    "Re-measured warp with a second gauge.",
                    listOf(AmendmentChange("deviations[0].measurement", "2⅜″", "2½″")),
                    "2026-12-16T17:00:00Z",
                    me,
                )
            val (amd, c2) =
                Records.seal(
                    RecordKind.AMENDMENT,
                    amendment.id,
                    DemoRailroad.RAILROAD_ID,
                    me,
                    key,
                    chain,
                    Records.amendment(amendment),
                    Instant.parse("2026-12-16T17:00:00Z"),
                )
            chain = c2
            assertEquals(HttpStatusCode.OK, client.push(session.token, amd).status)

            // Close the defect.
            val dev = payload.deviations.single()
            val rem =
                RemediationPayload(
                    UUID.randomUUID().toString(),
                    rec.recordId,
                    dev.id,
                    dev.code,
                    dev.milepost,
                    "Surfaced and tamped",
                    "2026-12-16",
                    TrackClass.CLASS_2,
                    me,
                )
            val (remRec, _) =
                Records.seal(
                    RecordKind.REMEDIATION,
                    rem.id,
                    DemoRailroad.RAILROAD_ID,
                    me,
                    key,
                    chain,
                    Records.remediation(rem),
                    Instant.parse("2026-12-16T17:30:00Z"),
                )
            assertEquals(HttpStatusCode.OK, client.push(session.token, remRec).status)

            val detail = client.get("/api/v1/records/${rec.recordId}") { bearerAuth(session.token) }.body<RecordDetail>()
            assertTrue(detail.verification.ok)
            assertEquals(1, detail.amendments.size)
            assertEquals(1, detail.remediations.size)
            assertEquals(rec.recordHash, detail.stored.record.recordHash)

            val state = client.get("/api/v1/state") { bearerAuth(session.token) }.body<RailroadState>()
            assertTrue(state.openDefects.none { it.deviation.id == dev.id })

            val verify = client.get("/api/v1/ledger/verify") { bearerAuth(session.token) }.body<LedgerReport>()
            assertTrue(verify.ok, verify.toString())
        }

    @Test
    fun `tampered signatures are refused`() =
        testApplication {
            val client = app()
            val session = client.token("demo.inspector")
            val me = Person(session.user.id, session.user.displayName)
            val key = SigningKey.generate()
            val deviceId = "tamper-" + UUID.randomUUID()
            client.post("/api/v1/keys") {
                bearerAuth(session.token)
                contentType(ContentType.Application.Json)
                setBody(mapOf("deviceId" to deviceId, "publicKey" to Ed25519.encode(key.publicKey)))
            }
            val p = inspection(me)
            val (rec, _) = Records.seal(RecordKind.INSPECTION, p.id, DemoRailroad.RAILROAD_ID, me, key, DeviceChain(deviceId), Records.inspection(p), now)
            val bad = rec.copy(signature = Ed25519.encode(SigningKey.generate().sign(Records.signingMessage(rec.recordHash))))
            val res = client.push(session.token, bad)
            assertEquals(HttpStatusCode.Conflict, res.status)
            assertTrue("Signature does not verify" in res.body<PushResult>().error!!)
        }

    @Test
    fun `map, exports and photos`() =
        testApplication {
            val client = app()
            val t = client.token("demo.roadmaster").token
            val map = client.get("/api/v1/map") { bearerAuth(t) }.body<JsonObject>()
            val kinds =
                map["features"]!!
                    .jsonArray
                    .map {
                        it.jsonObject["properties"]!!
                            .jsonObject["kind"]!!
                            .jsonPrimitive.content
                    }.toSet()
            assertEquals(setOf("line", "segment", "defect", "slow_order", "milepost"), kinds)

            val pdf = client.get("/api/v1/exports/audit.pdf?from=2026-11-01&to=2026-12-16") { bearerAuth(t) }
            assertEquals(HttpStatusCode.OK, pdf.status)
            assertTrue(pdf.readRawBytes().decodeToString(0, 5) == "%PDF-")

            val csv = client.get("/api/v1/exports/defects.csv") { bearerAuth(t) }.bodyAsText()
            assertTrue(csv.removePrefix("\uFEFF").startsWith("record_id,inspection_date,line,track"))
            assertTrue("Detail fracture" in csv)

            val insp = client.get("/api/v1/exports/inspections.csv") { bearerAuth(t) }.bodyAsText()
            assertTrue(insp.lines().size > 10)

            val recordId =
                client
                    .get("/api/v1/inspections") { bearerAuth(t) }
                    .body<List<JsonObject>>()
                    .first()["recordId"]!!
                    .jsonPrimitive.content
            val one = client.get("/api/v1/exports/records/$recordId.pdf") { bearerAuth(t) }
            assertEquals(HttpStatusCode.OK, one.status)

            val bytes = "fake jpeg bytes".toByteArray()
            val sha = Hashing.sha256Hex(bytes)
            val put =
                client.put("/api/v1/photos/$sha") {
                    bearerAuth(t)
                    contentType(ContentType.Image.JPEG)
                    setBody(bytes)
                }
            assertEquals(HttpStatusCode.OK, put.status, put.bodyAsText())
            val wrong =
                client.put("/api/v1/photos/${Hashing.sha256Hex("other")}") {
                    bearerAuth(t)
                    contentType(ContentType.Image.JPEG)
                    setBody(bytes)
                }
            assertEquals(HttpStatusCode.BadRequest, wrong.status)
            assertTrue(client.get("/api/v1/photos/$sha") { bearerAuth(t) }.readRawBytes().contentEquals(bytes))
        }

    @Test
    fun `admin endpoints need the admin role and the web app is served`() =
        testApplication {
            val client = app()
            val inspector = client.token("demo.inspector").token
            val create =
                client.post("/api/v1/admin/users") {
                    bearerAuth(inspector)
                    contentType(ContentType.Application.Json)
                    setBody(mapOf("username" to "x.user", "displayName" to "X", "role" to "INSPECTOR", "password" to "long-enough-password"))
                }
            assertEquals(HttpStatusCode.Forbidden, create.status)
            assertEquals(HttpStatusCode.Unauthorized, client.get("/api/v1/state").status)
            val html = client.get("/").bodyAsText()
            assertTrue("Tieplate" in html)
            assertNotNull(client.get("/api/v1/version").bodyAsText())
            assertEquals(HttpStatusCode.OK, client.get("/healthz").status)
        }
}
