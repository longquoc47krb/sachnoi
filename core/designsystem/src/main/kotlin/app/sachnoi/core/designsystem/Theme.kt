package app.sachnoi.core.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight

/** Light, dark, or following the phone. */
enum class ThemeMode(
    val label: String,
) {
    SYSTEM("Theo hệ thống"),
    LIGHT("Sáng"),
    DARK("Tối"),
}

/** "Editorial minimalism": paper cream, warm ink, burnt-orange accent; a deep night for listening. */
object SachNoiColors {
    val Paper = Color(0xFFF8F6F1)
    val PaperCard = Color(0xFFF2ECE3)
    val PaperLine = Color(0xFFE5DCCF)
    val Ink = Color(0xFF292929)
    val InkSoft = Color(0xFF6E655C)
    val Accent = Color(0xFFD98B55)

    /** Buttons and links on paper: deep enough for white text on it. */
    val AccentDeep = Color(0xFFC0662B)
    val AccentSoft = Color(0xFFF6E2D1)
    val Done = Color(0xFF3F9A5E)
    val Night = Color(0xFF17191E)
    val NightCard = Color(0xFF22252C)
    val NightLine = Color(0xFF30343C)
    val NightInk = Color(0xFFEEE8E0)
    val NightInkSoft = Color(0xFFA9A39B)
}

private val LightColors =
    lightColorScheme(
        primary = SachNoiColors.AccentDeep,
        onPrimary = Color.White,
        primaryContainer = SachNoiColors.AccentSoft,
        onPrimaryContainer = Color(0xFF6A3412),
        secondary = SachNoiColors.Accent,
        onSecondary = Color.White,
        secondaryContainer = SachNoiColors.AccentSoft,
        onSecondaryContainer = Color(0xFF6A3412),
        tertiary = Color(0xFF8A5A3B),
        onTertiary = Color.White,
        background = SachNoiColors.Paper,
        onBackground = SachNoiColors.Ink,
        surface = SachNoiColors.Paper,
        onSurface = SachNoiColors.Ink,
        surfaceVariant = SachNoiColors.PaperCard,
        onSurfaceVariant = SachNoiColors.InkSoft,
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = Color(0xFFF5F1EA),
        surfaceContainer = SachNoiColors.PaperCard,
        surfaceContainerHigh = Color(0xFFEDE5DA),
        surfaceContainerHighest = Color(0xFFE7DED1),
        outline = Color(0xFFCDBFAE),
        outlineVariant = SachNoiColors.PaperLine,
        error = Color(0xFFB3261E),
    )

private val DarkColors =
    darkColorScheme(
        primary = SachNoiColors.Accent,
        onPrimary = Color(0xFF2B1505),
        primaryContainer = Color(0xFF4A2D18),
        onPrimaryContainer = Color(0xFFF6D9C2),
        secondary = SachNoiColors.Accent,
        onSecondary = Color(0xFF2B1505),
        secondaryContainer = Color(0xFF3A2A1E),
        onSecondaryContainer = Color(0xFFF6D9C2),
        tertiary = Color(0xFFD7A37F),
        onTertiary = Color(0xFF2B1505),
        background = SachNoiColors.Night,
        onBackground = SachNoiColors.NightInk,
        surface = SachNoiColors.Night,
        onSurface = SachNoiColors.NightInk,
        surfaceVariant = SachNoiColors.NightCard,
        onSurfaceVariant = SachNoiColors.NightInkSoft,
        surfaceContainerLowest = Color(0xFF111317),
        surfaceContainerLow = Color(0xFF1B1D23),
        surfaceContainer = SachNoiColors.NightCard,
        surfaceContainerHigh = Color(0xFF292D35),
        surfaceContainerHighest = Color(0xFF31353E),
        outline = Color(0xFF4A4F59),
        outlineVariant = SachNoiColors.NightLine,
    )

/** Be Vietnam Pro: drawn for Vietnamese, its stacked diacritics stay clear at small sizes. */
val BeVietnamPro =
    FontFamily(
        Font(R.font.be_vietnam_pro_regular, FontWeight.Normal),
        Font(R.font.be_vietnam_pro_medium, FontWeight.Medium),
        Font(R.font.be_vietnam_pro_semibold, FontWeight.SemiBold),
        Font(R.font.be_vietnam_pro_semibold, FontWeight.Bold),
        Font(R.font.be_vietnam_pro_extrabold, FontWeight.ExtraBold),
    )

/** Fonts for quote cards (Vietnamese-complete, SIL Open Font License): two serifs, two script faces. */
val PlayfairDisplay = variableFont(R.font.playfair_display)
val LoraSerif = variableFont(R.font.lora)
val DancingScript = variableFont(R.font.dancing_script)
val Pacifico = FontFamily(Font(R.font.pacifico, FontWeight.Normal))

private fun variableFont(res: Int) =
    FontFamily(
        Font(res, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
        Font(res, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
        Font(res, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700))),
    )

/** Book text: the phone's serif (Noto Serif on Android), so nothing extra ships with the app. */
val BookSerif: FontFamily = FontFamily.Serif

private fun TextStyle.ui() = copy(fontFamily = BeVietnamPro)

private val AppTypography =
    Typography().let { t ->
        Typography(
            displayLarge = t.displayLarge.ui(),
            displayMedium = t.displayMedium.ui(),
            displaySmall = t.displaySmall.ui(),
            headlineLarge = t.headlineLarge.ui().copy(fontWeight = FontWeight.SemiBold),
            headlineMedium = t.headlineMedium.ui().copy(fontWeight = FontWeight.SemiBold),
            headlineSmall = t.headlineSmall.ui().copy(fontWeight = FontWeight.SemiBold),
            titleLarge = t.titleLarge.ui().copy(fontWeight = FontWeight.SemiBold),
            titleMedium = t.titleMedium.ui().copy(fontWeight = FontWeight.SemiBold),
            titleSmall = t.titleSmall.ui(),
            bodyLarge = t.bodyLarge.ui(),
            bodyMedium = t.bodyMedium.ui(),
            bodySmall = t.bodySmall.ui(),
            labelLarge = t.labelLarge.ui(),
            labelMedium = t.labelMedium.ui(),
            labelSmall = t.labelSmall.ui(),
        )
    }

@Composable
fun SachNoiTheme(
    mode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit,
) {
    val dark =
        when (mode) {
            ThemeMode.SYSTEM -> isSystemInDarkTheme()
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
        }
    MaterialTheme(colorScheme = if (dark) DarkColors else LightColors, typography = AppTypography, content = content)
}

/** The listening screen is always dark: calm at night, the cover stands out. */
@Composable
fun NightTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DarkColors, typography = AppTypography, content = content)
}
