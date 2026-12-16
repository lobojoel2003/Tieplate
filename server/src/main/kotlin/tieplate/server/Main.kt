package tieplate.server

import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import org.slf4j.LoggerFactory
import tieplate.core.api.Role
import tieplate.core.ledger.Records
import tieplate.core.record.ReferenceData
import tieplate.server.api.AppDeps
import tieplate.server.api.tieplate
import tieplate.server.db.Db
import tieplate.server.db.Railroads
import tieplate.server.db.Reference
import tieplate.server.db.Users
import tieplate.server.demo.DemoSeeder
import tieplate.server.service.LedgerService
import java.io.File
import java.time.Clock
import java.util.UUID
import kotlin.system.exitProcess

private val log = LoggerFactory.getLogger("tieplate.server")

private const val USAGE = """Tieplate server

Usage: tieplate-server [command]

Commands:
  serve                     Migrate the database and start the server (default)
  migrate                   Apply database migrations and exit
  verify                    Recompute every hash chain and signature; exit 1 on any problem
  import-reference FILE     Create or update a railroad, its lines and segments from a JSON file
  create-user RAILROAD_ID USERNAME "DISPLAY NAME" ROLE [QUALIFICATION]
                            Create a user; the password is read from TIEPLATE_NEW_USER_PASSWORD
  version                   Print the version and exit

Configuration is read from environment variables; see README.md."""

fun main(args: Array<String>) {
    val cmd = args.firstOrNull() ?: "serve"
    if (cmd == "version" || cmd == "--version") {
        println("Tieplate server ${BuildInfo.display}")
        return
    }
    if (cmd == "help" || cmd == "--help" || cmd == "-h") {
        println(USAGE)
        return
    }
    val config = ServerConfig.fromEnv()
    val clock = Clock.systemUTC()
    val db = Db.connect(config)
    try {
        db.migrate()
        when (cmd) {
            "serve" -> serve(config, db, clock)
            "migrate" -> println("Database is up to date.")
            "verify" -> exitProcess(verify(db, clock))
            "import-reference" -> importReference(db, File(args.getOrNull(1) ?: fail("import-reference needs a file")))
            "create-user" -> createUser(db, args.drop(1))
            else -> fail("Unknown command '$cmd'\n\n$USAGE")
        }
    } finally {
        if (cmd != "serve") db.close()
    }
}

private fun fail(message: String): Nothing {
    System.err.println(message)
    exitProcess(2)
}

private fun serve(
    config: ServerConfig,
    db: Db,
    clock: Clock,
) {
    if (config.demo && DemoSeeder.seedIfEmpty(db, clock)) {
        log.info("Demo mode: sign in at http://localhost:${config.port} as demo.roadmaster / ${DemoSeeder.PASSWORD}")
    }
    bootstrapAdmin(config, db)
    log.info("Tieplate server {} listening on {}:{}", BuildInfo.display, config.host, config.port)
    embeddedServer(Netty, port = config.port, host = config.host) {
        tieplate(AppDeps(config, db, clock))
    }.start(wait = true)
}

private fun bootstrapAdmin(
    config: ServerConfig,
    db: Db,
) {
    val user = config.bootstrapAdminUser ?: return
    val password = config.bootstrapAdminPassword ?: return
    db.tx {
        val railroad = Railroads.all(this).firstOrNull()
        when {
            railroad == null -> {
                log.warn("TIEPLATE_ADMIN_USER is set but no railroad exists yet; run import-reference first.")
            }

            Users.count(this) > 0L -> {
                Unit
            }

            else -> {
                Users.create(this, UUID.fromString(railroad.id), user, "Administrator", Role.ADMIN, password)
                log.info("Created administrator {}", user)
            }
        }
    }
}

private fun verify(
    db: Db,
    clock: Clock,
): Int {
    val ledger = LedgerService(db, clock)
    var problems = 0
    for (rr in db.tx { Railroads.all(this) }) {
        val r = ledger.verify(UUID.fromString(rr.id))
        val all = r.chain.problems + r.signatureProblems + r.deviceChainProblems
        println("${rr.name}: ${r.chain.entries} records, head ${r.chain.headHash} — ${if (all.isEmpty()) "verified" else "${all.size} problem(s)"}")
        all.forEach { println("  - $it") }
        problems += all.size
    }
    return if (problems == 0) 0 else 1
}

private fun importReference(
    db: Db,
    file: File,
) {
    val ref = Records.json.decodeFromString(ReferenceData.serializer(), file.readText())
    db.tx {
        if (Railroads.get(this, UUID.fromString(ref.railroad.id)) == null) Railroads.insert(this, ref.railroad)
        Reference.save(this, UUID.fromString(ref.railroad.id), ref.lines, ref.segments)
    }
    println("Imported ${ref.railroad.name}: ${ref.lines.size} line(s), ${ref.segments.size} segment(s).")
}

private fun createUser(
    db: Db,
    a: List<String>,
) {
    if (a.size < 4) fail("create-user RAILROAD_ID USERNAME \"DISPLAY NAME\" ROLE [QUALIFICATION]")
    val password = System.getenv("TIEPLATE_NEW_USER_PASSWORD") ?: fail("Set TIEPLATE_NEW_USER_PASSWORD")
    val u =
        db.tx {
            Users.create(this, UUID.fromString(a[0]), a[1].lowercase(), a[2], Role.valueOf(a[3].uppercase()), password, a.getOrNull(4))
        }
    println("Created ${u.role.name.lowercase()} ${u.username} (${u.id}).")
}
