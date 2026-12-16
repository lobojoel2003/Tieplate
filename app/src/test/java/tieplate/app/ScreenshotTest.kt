package tieplate.app

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tieplate.app.domain.DraftDeviation
import tieplate.app.domain.InspectionDraft
import tieplate.app.location.Fix
import tieplate.app.ui.Here
import tieplate.app.ui.SyncUi
import tieplate.app.ui.screens.DefectScreen
import tieplate.app.ui.screens.InspectionScreen
import tieplate.app.ui.screens.RecordDetailScreen
import tieplate.app.ui.screens.RecordsScreen
import tieplate.app.ui.screens.ReviewScreen
import tieplate.app.ui.screens.RunScreen
import tieplate.app.ui.screens.SetupScreen
import tieplate.app.ui.theme.TieplateTheme
import tieplate.core.demo.DemoHistory
import tieplate.core.demo.DemoRailroad
import tieplate.core.ledger.SigningKey
import tieplate.core.lrs.LinearReferencer
import tieplate.core.part213.TrackClass
import tieplate.core.record.RailSide
import tieplate.core.record.RecordKind
import tieplate.core.state.TrackState
import tieplate.core.units.Milepost
import java.io.File
import java.time.LocalDate

/**
 * Renders the real Compose screens with demo data. The images double as the
 * README screenshots: run `./gradlew :app:recordRoborazziDebug` to refresh them.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class ScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val ref = DemoRailroad.reference
    private val today = LocalDate.parse("2026-12-16")
    private val records = DemoHistory(today, SigningKey.generate(), SigningKey.generate(), "1.0.0").generate()
    private val lrs = LinearReferencer(DemoRailroad.bluffSubdivision)
    private val out = File(System.getProperty("tieplate.screenshots") ?: "build/outputs/roborazzi")

    private fun shot(
        name: String,
        content: @Composable () -> Unit,
    ) {
        compose.setContent { TieplateTheme(dark = false) { content() } }
        compose.onRoot().captureRoboImage(File(out, "$name.png").path)
    }

    private fun hereAt(mp: Long): Here {
        val p = lrs.pointAt(Milepost(mp))
        val loc = lrs.locate(p)
        return Here(Fix(p, 4f, 22f, 0), loc, "Bluff Subdivision", ref.segments.first { it.id == "bluff-02" }, 0.3)
    }

    private val draft =
        InspectionDraft(
            id = "draft-1",
            lineId = DemoRailroad.BLUFF_LINE_ID,
            segmentIds = listOf("bluff-01", "bluff-02"),
            startedAt = "2026-12-16T13:05:00Z",
            fromMp = 0,
            toMp = 9_230,
            tracksTraversed = listOf("Main"),
            deviations =
                listOf(
                    DraftDeviation(code = "GAGE_WIDE", milepost = 4_380, valueText = "4' 9 7/8", rail = RailSide.BOTH, optionIndex = 0),
                    DraftDeviation(code = "CROSSTIES", milepost = 7_910, valueText = "7", optionIndex = 1),
                ),
        )

    @Test
    fun setup() = shot("app-setup") { SetupScreen("1.0.0 (build 1, demo)", onLogin = { _, _, _, _ -> }, onDemo = {}) }

    @Test
    fun run() =
        shot("app-run") {
            RunScreen(
                DemoRailroad.railroad.name,
                hereAt(9_034),
                simulated = false,
                statuses = TrackState.segmentStatuses(ref, records, today).sortedBy { TrackState.urgency.indexOf(it.worst) },
                openDefects = TrackState.openDefects(records),
                sync = SyncUi(pending = 1, oldestPending = null),
                hasDraft = false,
                draftDeviations = 0,
                onStart = {},
                onSync = {},
                onDefect = {},
            )
        }

    @Test
    fun inspection() =
        shot("app-inspection") {
            InspectionScreen(draft, ref, 9_230, {}, {}, {}, {}, {}, {}, {})
        }

    @Test
    fun defect() =
        shot("app-defect") {
            DefectScreen(
                DraftDeviation(code = "GAGE_WIDE", milepost = 4_380, valueText = "4' 9 7/8", rail = RailSide.BOTH, optionIndex = 0),
                TrackClass.CLASS_3,
                { File(it) },
                {},
                {},
                {},
                {},
                {},
            )
        }

    @Test
    fun railDefect() =
        shot("app-rail-defect") {
            DefectScreen(
                DraftDeviation(code = "RAIL_DETAIL_FRACTURE", milepost = 17_465, valueText = "15", rail = RailSide.RIGHT, optionIndex = 0),
                TrackClass.CLASS_2,
                { File(it) },
                {},
                {},
                {},
                {},
                {},
            )
        }

    @Test
    fun review() = shot("app-review") { ReviewScreen(draft, ref, "Sam Ortega", "213.7(b) track inspector", {}, {}) }

    @Test
    fun records() = shot("app-records") { RecordsScreen(records, emptyMap(), {}) }

    @Test
    fun recordDetail() =
        shot("app-record") {
            val amended = TrackState.amendmentsByRecord(records).keys.first()
            val rec = records.first { it.recordId == amended && it.kind == RecordKind.INSPECTION }
            RecordDetailScreen(rec, records, null, {}, {}, {})
        }
}
