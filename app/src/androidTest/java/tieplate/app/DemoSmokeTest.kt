package tieplate.app

import android.Manifest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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

    @Test
    fun demoInspectionCanBeSigned() {
        compose.onNodeWithText("Try the demo railroad, offline").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Start inspection"), 20_000)
        compose.waitUntilAtLeastOneExists(hasText("MP", substring = false), 20_000)
        compose.onNodeWithText("Start inspection").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Review and sign"), 10_000)
        compose.onNodeWithText("Review and sign").performScrollTo().performClick()
        compose.waitUntilAtLeastOneExists(hasText("Sign and lock"), 10_000)
        compose.onNodeWithText("Sign and lock").performScrollTo().performClick()
        compose.onNodeWithText("Sign").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Signed and locked"), 10_000)
    }
}
