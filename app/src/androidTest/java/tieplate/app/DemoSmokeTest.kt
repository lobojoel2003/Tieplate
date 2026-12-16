package tieplate.app

import android.Manifest
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.printToString
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

/**
 * Runs on an emulator in CI: the demo railroad loads, an inspection is started
 * from the simulated hi-rail run, and signing it locks the record on the device.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class DemoSmokeTest {
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: RuleChain =
        RuleChain
            .outerRule(GrantPermissionRule.grant(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            .around(compose)

    /** Waits for [text]; on timeout the failure message includes the screen's semantics tree. */
    private fun waitFor(
        text: String,
        timeoutMillis: Long = 30_000,
    ) {
        try {
            compose.waitUntilAtLeastOneExists(hasText(text), timeoutMillis)
        } catch (e: ComposeTimeoutException) {
            val tree = runCatching { compose.onRoot(useUnmergedTree = false).printToString(maxDepth = 6) }.getOrDefault("(no tree)")
            throw AssertionError("'$text' did not appear. Screen:\n${tree.take(3000)}", e)
        }
    }

    /** Taps [text], scrolling to it first when it sits in a scrolling container. */
    private fun tap(text: String) {
        val node = compose.onNodeWithText(text)
        runCatching { node.performScrollTo() }
        node.performClick()
        compose.waitForIdle()
    }

    @Test
    fun demoInspectionCanBeSigned() {
        waitFor("Try the demo railroad, offline")
        tap("Try the demo railroad, offline")
        waitFor("Start inspection")
        tap("Start inspection")
        waitFor("Review and sign")
        tap("Review and sign")
        waitFor("Sign and lock")
        tap("Sign and lock")
        waitFor("Sign")
        compose.onNodeWithText("Sign").performClick()
        waitFor("Signed and locked")
    }
}
