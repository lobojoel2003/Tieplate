package tieplate.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import tieplate.core.part213.DueState
import tieplate.core.part213.Severity

object TieplateColors {
    val Navy = Color(0xFF0F2A3D)
    val Navy2 = Color(0xFF173B54)
    val Amber = Color(0xFFF2A900)
    val AmberDark = Color(0xFF8A5A00)
    val Steel = Color(0xFFC9D4DD)
    val Ok = Color(0xFF2E7D32)
    val Due = Color(0xFFC99200)
    val Soon = Color(0xFFE8710A)
    val Over = Color(0xFFC62828)
    val Before = Color(0xFF5C6BC0)

    fun of(s: DueState): Color =
        when (s) {
            DueState.OK -> Ok
            DueState.DUE -> Due
            DueState.DUE_SOON -> Soon
            DueState.OVERDUE, DueState.NEVER -> Over
            DueState.BEFORE_USE -> Before
        }

    fun of(s: Severity): Color =
        when (s) {
            Severity.OK -> Ok
            Severity.LIMITED -> Due
            Severity.RESTRICTED -> Soon
            Severity.STOP -> Over
        }
}

private val light =
    lightColorScheme(
        primary = TieplateColors.Navy,
        onPrimary = Color.White,
        primaryContainer = Color(0xFFD7E5F0),
        onPrimaryContainer = TieplateColors.Navy,
        secondary = TieplateColors.Amber,
        onSecondary = Color(0xFF1F1600),
        secondaryContainer = Color(0xFFFFE8A8),
        onSecondaryContainer = Color(0xFF261A00),
        tertiary = TieplateColors.Ok,
        error = TieplateColors.Over,
        background = Color(0xFFF6F8FA),
        surface = Color.White,
        surfaceVariant = Color(0xFFEDF1F4),
        onSurfaceVariant = Color(0xFF4F5B64),
        outline = Color(0xFFB9C3CB),
        outlineVariant = Color(0xFFDDE3E8),
    )

private val dark =
    darkColorScheme(
        primary = Color(0xFF9CCAEB),
        onPrimary = Color(0xFF00344F),
        primaryContainer = TieplateColors.Navy2,
        onPrimaryContainer = Color(0xFFD7E5F0),
        secondary = TieplateColors.Amber,
        onSecondary = Color(0xFF1F1600),
        tertiary = Color(0xFF81C784),
        error = Color(0xFFFF8A80),
        background = Color(0xFF0B1620),
        surface = Color(0xFF101E29),
        surfaceVariant = Color(0xFF1A2A36),
        onSurfaceVariant = Color(0xFFB4C2CC),
    )

private val base = Typography()
private val typography =
    Typography(
        displayLarge = base.displayLarge.copy(fontWeight = FontWeight.Black, letterSpacing = (-1).sp),
        headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.Bold),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.Bold),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = base.labelLarge.copy(fontWeight = FontWeight.SemiBold),
    )

val Mono = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp)

@Composable
fun TieplateTheme(
    dark: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(colorScheme = if (dark) tieplate.app.ui.theme.dark else light, typography = typography, content = content)
}
