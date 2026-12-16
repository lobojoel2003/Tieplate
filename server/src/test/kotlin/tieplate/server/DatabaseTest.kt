package tieplate.server

import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.TestInstance
import tieplate.core.demo.DemoRailroad
import tieplate.core.lrs.LinearReferencer
import tieplate.core.part213.DueState
import tieplate.core.units.Milepost
import tieplate.server.db.Db
import tieplate.server.demo.DemoSeeder
import tieplate.server.service.LedgerService
import tieplate.server.service.StateService
import java.sql.SQLException
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DatabaseTest {
    private lateinit var db: Db
    private lateinit var name: String
    private val clock = Clock.fixed(Instant.parse("2026-12-16T18:00:00Z"), ZoneOffset.UTC)
    private val rr = UUID.fromString(DemoRailroad.RAILROAD_ID)

    @BeforeAll
    fun setUp() {
        TestDb.create().let { (d, n) ->
            db = d
            name = n
        }
        assertTrue(DemoSeeder.seedIfEmpty(db, clock))
    }

    @AfterAll
    fun tearDown() = TestDb.drop(db, name)

    @Test
    fun `postgis linear referencing agrees with the core module`() {
        val lrs = LinearReferencer(DemoRailroad.bluffSubdivision)
        for (mp in listOf(0L, 1_234L, 4_380L, 9_140L, 11_600L, 17_465L, 20_125L)) {
            val p = lrs.pointAt(Milepost(mp))
            val (sqlMp, offset) =
                db.tx {
                    one("SELECT milepost, offset_m FROM tp_locate(?, ?, ?)", rr, p.lon, p.lat) { it.getLong(1) to it.getDouble(2) }!!
                }
            assertTrue(abs(sqlMp - mp) <= 1, "MP $mp: PostGIS says $sqlMp")
            assertTrue(offset < 0.5, "offset $offset")
            val (lat, lon) =
                db.tx {
                    one("SELECT ST_Y(g), ST_X(g) FROM (SELECT tp_point_at(?, ?) g) q", DemoRailroad.BLUFF_LINE_ID, mp) { it.getDouble(1) to it.getDouble(2) }!!
                }
            assertTrue(LinearReferencer.distance(p, tieplate.core.lrs.GeoPoint(lat, lon)) < 1.0, "point at MP $mp")
            val dist = db.tx { one("SELECT tp_distance_at(?, ?)", DemoRailroad.BLUFF_LINE_ID, mp) { it.getDouble(1) }!! }
            assertEquals(lrs.distanceAt(Milepost(mp)), dist, 0.01)
        }
        for ((a, b) in listOf(0L to 6_500L, 6_500L to 11_600L, 11_600L to 16_000L, 16_000L to 20_125L, 4_330L to 4_430L)) {
            val sqlLen =
                db.tx {
                    one("SELECT ST_Length(tp_slice(?, ?, ?)::geography, false)", DemoRailroad.BLUFF_LINE_ID, a, b) { it.getDouble(1) }!!
                }
            val expected = lrs.distanceAt(Milepost(b)) - lrs.distanceAt(Milepost(a))
            assertEquals(expected, sqlLen, 1.0, "slice MP $a–$b")
        }
        val off = db.tx { query("SELECT * FROM tp_locate(?, ?, ?)", rr, -101.0, 41.0) { 1 } }
        assertTrue(off.isEmpty(), "a point far from the railroad locates to nothing")
    }

    @Test
    fun `ledger and read models refuse updates deletes and truncation`() {
        for (sql in listOf(
            "UPDATE ledger SET kind = 'INSPECTION'",
            "DELETE FROM ledger",
            "TRUNCATE ledger CASCADE",
            "UPDATE inspection SET track_class = 'CLASS_5'",
            "DELETE FROM deviation",
            "UPDATE amendment SET reason = 'x'",
        )) {
            val e = assertFailsWith<SQLException>(sql) { db.tx { update(sql) } }
            assertTrue("append-only" in (e.message ?: ""), e.message)
        }
        val e = assertFailsWith<SQLException> { db.tx { update("UPDATE author_key SET user_id = (SELECT id FROM app_user WHERE username = 'demo.admin')") } }
        assertTrue("only be revoked" in (e.message ?: ""), e.message)
    }

    @Test
    fun `seeded demo ledger verifies and derives the expected state`() {
        val ledger = LedgerService(db, clock)
        val report = ledger.verify(rr)
        assertTrue(report.ok, report.toString())
        assertTrue(report.chain.entries > 10)
        val state = StateService(db, ledger, clock).state(rr)
        val byId = state.segments.associateBy { it.segment.id }
        assertEquals(DueState.OVERDUE, byId.getValue("bluff-sdg").track.state)
        assertEquals(3, state.openDefects.size)
        assertEquals(2, state.summary.slowOrders)
    }

    @Test
    fun `tampering below the triggers is still detected`() {
        // A database superuser can switch triggers off; the hash chain still exposes the edit.
        val (other, otherName) = TestDb.create()
        try {
            DemoSeeder.seedIfEmpty(other, clock)
            other.tx {
                update("ALTER TABLE ledger DISABLE TRIGGER ALL")
                update("UPDATE ledger SET canonical = replace(canonical, '\"milepost\":9140', '\"milepost\":9999') WHERE canonical LIKE '%\"milepost\":9140%'")
                update("ALTER TABLE ledger ENABLE TRIGGER ALL")
            }
            val report = LedgerService(other, clock).verify(rr)
            assertFalse(report.ok)
            assertTrue(report.signatureProblems.isNotEmpty())
        } finally {
            TestDb.drop(other, otherName)
        }
    }
}
