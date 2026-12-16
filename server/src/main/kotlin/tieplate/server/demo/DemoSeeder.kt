package tieplate.server.demo

import org.slf4j.LoggerFactory
import tieplate.core.api.Role
import tieplate.core.demo.DemoHistory
import tieplate.core.demo.DemoRailroad
import tieplate.core.ledger.SigningKey
import tieplate.server.db.Db
import tieplate.server.db.Keys
import tieplate.server.db.Railroads
import tieplate.server.db.Reference
import tieplate.server.db.Users
import tieplate.server.service.LedgerService
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/**
 * Loads the fictional Prairie Bluff & Western with five weeks of signed
 * history, so a new install has something to look at. Only runs on an empty
 * database and only when TIEPLATE_DEMO=true.
 */
object DemoSeeder {
    const val PASSWORD: String = "tieplate-demo"
    private val log = LoggerFactory.getLogger(DemoSeeder::class.java)

    fun seedIfEmpty(
        db: Db,
        clock: Clock,
    ): Boolean {
        if (db.tx { Railroads.all(this) }.isNotEmpty()) return false
        val ref = DemoRailroad.reference
        val rrId = UUID.fromString(ref.railroad.id)
        val inspectorKey = SigningKey.generate()
        val roadmasterKey = SigningKey.generate()
        val history = DemoHistory(LocalDate.now(clock.withZone(ZoneId.of(ref.railroad.timezone))), inspectorKey, roadmasterKey, "demo seed")
        val records = history.generate()
        val inspector = DemoRailroad.inspector
        val roadmaster = DemoRailroad.roadmaster
        val users =
            db.tx {
                Railroads.insert(this, ref.railroad)
                Reference.save(this, rrId, ref.lines, ref.segments)
                val i =
                    Users.create(
                        this,
                        rrId,
                        "demo.inspector",
                        inspector.name,
                        Role.INSPECTOR,
                        PASSWORD,
                        inspector.qualification,
                        UUID.fromString(inspector.userId),
                    )
                val r =
                    Users.create(
                        this,
                        rrId,
                        "demo.roadmaster",
                        roadmaster.name,
                        Role.ROADMASTER,
                        PASSWORD,
                        roadmaster.qualification,
                        UUID.fromString(roadmaster.userId),
                    )
                Users.create(this, rrId, "demo.admin", "Demo Administrator", Role.ADMIN, PASSWORD)
                Keys.register(this, i.id, "demo-tablet-ortega", inspectorKey.publicKey)
                Keys.register(this, r.id, "demo-tablet-brandt", roadmasterKey.publicKey)
                mapOf(i.id.toString() to i, r.id.toString() to r)
            }
        val ledger = LedgerService(db, clock)
        for (rec in records) {
            // Records reach the server a few minutes after they are signed, as when a truck has signal.
            val received = Instant.parse(rec.signedAt).plusSeconds(180L + (rec.deviceSeq * 37) % 600)
            ledger.ingest(users.getValue(rec.authorId), rec, received)
        }
        log.info("Seeded demo railroad {} with {} signed records. Sign in as demo.roadmaster / {}", ref.railroad.name, records.size, PASSWORD)
        return true
    }
}
