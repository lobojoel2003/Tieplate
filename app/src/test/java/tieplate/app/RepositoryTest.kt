package tieplate.app

import android.content.Context
import android.database.sqlite.SQLiteException
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import tieplate.app.data.InMemoryKeyVault
import tieplate.app.data.Repository
import tieplate.app.data.Session
import tieplate.app.data.Settings
import tieplate.app.data.TieplateDatabase
import tieplate.app.domain.DraftDeviation
import tieplate.app.domain.InspectionDraft
import tieplate.core.demo.DemoRailroad
import tieplate.core.ledger.Hashing
import tieplate.core.ledger.Records
import tieplate.core.part213.RemedialType
import tieplate.core.part213.TrackClass
import tieplate.core.record.AmendmentChange
import tieplate.core.record.RecordKind
import tieplate.core.state.TrackState
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class RepositoryTest {
    private lateinit var db: TieplateDatabase
    private lateinit var repo: Repository
    private lateinit var settings: Settings
    private val keys = InMemoryKeyVault()
    private val clock = Clock.fixed(Instant.parse("2026-12-16T20:30:00Z"), ZoneOffset.UTC)
    private val session =
        Session(
            Session.Mode.DEMO,
            userId = DemoRailroad.inspector.userId,
            username = "demo.inspector",
            displayName = "Sam Ortega",
            qualification = "213.7(b) track inspector",
            role = "INSPECTOR",
            railroadId = DemoRailroad.RAILROAD_ID,
            railroadName = "PBW",
        )

    @Before
    fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = TieplateDatabase.inMemory(ctx)
        settings = Settings(ctx.getSharedPreferences("test", Context.MODE_PRIVATE))
        repo = Repository(db, keys, settings, File(ctx.filesDir, "photos"), clock, "test")
    }

    @After
    fun tearDown() = db.close()

    private fun draft() =
        InspectionDraft(
            lineId = DemoRailroad.BLUFF_LINE_ID,
            segmentIds = listOf("bluff-01"),
            startedAt = "2026-12-16T19:00:00Z",
            fromMp = 0,
            toMp = 6_500,
            deviations = listOf(DraftDeviation(code = "GAGE_WIDE", milepost = 4_380, valueText = "4' 9 7/8", optionIndex = 0)),
        )

    @Test
    fun `a signed draft becomes a verified, chained, append-only record`() =
        runTest {
            val ref = DemoRailroad.reference
            val d = draft()
            assertEquals(emptyList<String>(), d.problems(ref))
            val dev = d.deviations.single()
            assertEquals(RemedialType.RECLASSIFIED, dev.chosenOption(TrackClass.CLASS_3)!!.type)

            repo.saveDraft(d)
            val first = repo.signInspection(session, ref, d)
            assertTrue(Records.verify(first, keys.signingKey().publicKey).ok)
            assertEquals(1L, first.deviceSeq)
            assertEquals(Hashing.GENESIS, first.prevDeviceHash)
            assertEquals(null, repo.draft.first())

            val p = Records.inspectionOf(first)
            assertEquals("2026-12-16", p.date)
            assertEquals(TrackClass.CLASS_3, p.trackClass)
            assertEquals(
                10,
                p.deviations
                    .single()
                    .remedy.freightMph,
            )
            assertEquals(
                4_330L,
                p.deviations
                    .single()
                    .remedy.limitsFromMp,
            )

            val second = repo.signAmendment(session, first, "Re-measured", listOf(AmendmentChange("remarks", null, "Gage re-measured")))
            assertEquals(2L, second.deviceSeq)
            assertEquals(first.recordHash, second.prevDeviceHash)
            assertEquals(RecordKind.AMENDMENT, second.kind)

            val pending = repo.pendingUploads()
            assertEquals(listOf(first.recordId, second.recordId), pending.map { it.recordId })
            assertEquals(emptyList<String>(), Records.verifyDeviceChain(pending))

            val open = TrackState.openDefects(pending)
            assertEquals(1, open.size)
            val repair = repo.signRemediation(session, ref, first, open.single().deviation.id, "Regaged", TrackClass.CLASS_3)
            assertTrue(TrackState.openDefects(repo.pendingUploads()).isEmpty())
            assertEquals(3L, repair.deviceSeq)

            // SQLite refuses to change or delete a stored record.
            val sql = db.openHelper.writableDatabase
            var refused = 0
            for (stmt in listOf("UPDATE records SET json = '{}'", "DELETE FROM records")) {
                try {
                    sql.execSQL(stmt)
                } catch (e: SQLiteException) {
                    refused++
                }
            }
            assertEquals(2, refused)
        }

    @Test
    fun `drafts with missing information cannot be signed`() {
        val ref = DemoRailroad.reference
        val d = draft().copy(segmentIds = emptyList(), deviations = listOf(DraftDeviation(code = "WARP", milepost = 1_000)))
        val problems = d.problems(ref)
        assertTrue(problems.any { "segments" in it })
        assertTrue(problems.any { "Warp" in it })
    }

    @Test
    fun `server records are stored once`() =
        runTest {
            val rec = repo.signInspection(session, DemoRailroad.reference, draft())
            repo.storeFromServer(listOf(tieplate.core.api.StoredRecord(1, "2026-12-16T20:31:00Z", "a".repeat(64), Hashing.GENESIS, rec)))
            assertEquals(1, repo.records.first().size)
            assertTrue(repo.pendingUploads().isEmpty())
            assertFalse(repo.receipts.first().isEmpty())
        }
}
