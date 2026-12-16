package tieplate.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import tieplate.app.data.ApiClient
import tieplate.app.data.InMemoryKeyVault
import tieplate.app.data.Repository
import tieplate.app.data.Session
import tieplate.app.data.Settings
import tieplate.app.data.TieplateDatabase
import tieplate.app.domain.InspectionDraft
import tieplate.app.sync.SyncEngine
import tieplate.core.api.PushResult
import tieplate.core.api.Receipt
import tieplate.core.api.RecordsPage
import tieplate.core.api.RegisterKeyResponse
import tieplate.core.demo.DemoRailroad
import tieplate.core.record.ReferenceData
import java.io.File
import java.time.Clock

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class SyncEngineTest {
    private val server = MockWebServer()
    private lateinit var db: TieplateDatabase
    private val json =
        Json {
            encodeDefaults = true
            explicitNulls = false
        }

    @Before
    fun start() = server.start()

    @After
    fun stop() {
        server.close()
        db.close()
    }

    @Test
    fun `uploads in device order, keeps receipts and pulls the ledger`() =
        runTest {
            val ctx = ApplicationProvider.getApplicationContext<Context>()
            db = TieplateDatabase.inMemory(ctx)
            val settings = Settings(ctx.getSharedPreferences("sync-test", Context.MODE_PRIVATE))
            val keys = InMemoryKeyVault()
            val repo = Repository(db, keys, settings, File(ctx.filesDir, "p"), Clock.systemUTC(), "test")
            val session =
                Session(
                    Session.Mode.SERVER,
                    server.url("/").toString(),
                    "tp_token",
                    DemoRailroad.inspector.userId,
                    "demo.inspector",
                    "Sam Ortega",
                    null,
                    "INSPECTOR",
                    DemoRailroad.RAILROAD_ID,
                    "PBW",
                )
            settings.save(session)
            val rec =
                repo.signInspection(
                    session,
                    DemoRailroad.reference,
                    InspectionDraft(
                        lineId = DemoRailroad.BLUFF_LINE_ID,
                        segmentIds = listOf("bluff-02"),
                        startedAt = "2026-12-16T15:00:00Z",
                        fromMp = 6_500,
                        toMp = 11_600,
                    ),
                )

            server.enqueue(
                MockResponse(
                    body =
                        json.encodeToString(
                            RegisterKeyResponse.serializer(),
                            RegisterKeyResponse(keys.signingKey().keyId, settings.deviceId, "2026-12-16T15:00:00Z"),
                        ),
                ),
            )
            server.enqueue(MockResponse(body = json.encodeToString(ReferenceData.serializer(), DemoRailroad.reference)))
            server.enqueue(
                MockResponse(
                    body = json.encodeToString(PushResult.serializer(), PushResult(listOf(Receipt(rec.recordId, 18, "b".repeat(64), "2026-12-16T15:01:00Z")))),
                ),
            )
            server.enqueue(MockResponse(body = json.encodeToString(RecordsPage.serializer(), RecordsPage(emptyList(), 18, false))))

            val engine = SyncEngine(repo, settings, { keys.signingKey() }) { s -> ApiClient(s.serverUrl, { s.token }) }
            val outcome = engine.sync()
            assertNull(outcome.error)
            assertEquals(1, outcome.uploaded)
            assertTrue(repo.pendingUploads().isEmpty())
            assertEquals(
                18L,
                repo.receipts
                    .first()
                    .getValue(rec.recordId)
                    .serverSeq,
            )
            assertEquals(18L, settings.lastPulledSeq)
            assertTrue(settings.session.value!!.keyRegistered)

            val register = server.takeRequest()
            assertEquals("/api/v1/keys", register.url.encodedPath)
            assertEquals("Bearer tp_token", register.headers["Authorization"])
            server.takeRequest()
            val push = server.takeRequest()
            assertTrue(push.body!!.utf8().contains(rec.recordHash))
        }
}
