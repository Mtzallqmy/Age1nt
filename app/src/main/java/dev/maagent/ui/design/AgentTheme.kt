package dev.maagent.ui.design

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

enum class AgentThemeMode { System, Light, Dark, Amoled }

/** Shared spacing for panels, grouped controls, and compact lists. */
object AgentSpacing {
    val compact = 4.dp
    val item = 8.dp
    val group = 12.dp
    val panel = 16.dp
    val page = 24.dp
}

private val light = lightColorScheme(
    primary = Color(0xff056457), onPrimary = Color.White,
    primaryContainer = Color(0xffd2f4e9), onPrimaryContainer = Color(0xff0b3c33),
    inversePrimary = Color(0xff8ae3cd),
    secondary = Color(0xff4f5c78), onSecondary = Color.White,
    secondaryContainer = Color(0xffe1e8ff), onSecondaryContainer = Color(0xff25334e),
    tertiary = Color(0xff6b5087), onTertiary = Color.White,
    tertiaryContainer = Color(0xfff0e1ff), onTertiaryContainer = Color(0xff392052),
    background = Color(0xfff6f8fc), onBackground = Color(0xff172135),
    surface = Color(0xfffcfdff), onSurface = Color(0xff172135),
    surfaceVariant = Color(0xffe6eaf3), onSurfaceVariant = Color(0xff414d63),
    surfaceContainer = Color(0xffedf1f8), surfaceContainerHigh = Color(0xffe6ebf5),
    surfaceContainerHighest = Color(0xffdfe6f2), surfaceContainerLow = Color(0xfff2f5fb),
    surfaceContainerLowest = Color.White,
    outline = Color(0xff6f7b91), outlineVariant = Color(0xffc4cedf),
    inverseSurface = Color(0xff2c374b), inverseOnSurface = Color(0xfff0f4ff),
)

private val dark = darkColorScheme(
    primary = Color(0xff8ae3cd), onPrimary = Color(0xff0b3c33),
    primaryContainer = Color(0xff16483f), onPrimaryContainer = Color(0xffb5f7e5),
    inversePrimary = Color(0xff056457),
    secondary = Color(0xffbfcdf0), onSecondary = Color(0xff293551),
    secondaryContainer = Color(0xff333f5d), onSecondaryContainer = Color(0xffe1e8ff),
    tertiary = Color(0xffdec3fa), onTertiary = Color(0xff42265c),
    tertiaryContainer = Color(0xff52396a), onTertiaryContainer = Color(0xfff0e1ff),
    background = Color(0xff0e1524), onBackground = Color(0xffecf1fc),
    surface = Color(0xff121a2b), onSurface = Color(0xffecf1fc),
    surfaceVariant = Color(0xff2b364b), onSurfaceVariant = Color(0xffc3cee4),
    surfaceContainer = Color(0xff1c2639), surfaceContainerHigh = Color(0xff242e43),
    surfaceContainerHighest = Color(0xff2b364b), surfaceContainerLow = Color(0xff171f31),
    surfaceContainerLowest = Color(0xff0b1120),
    outline = Color(0xff96a3bc), outlineVariant = Color(0xff42506a),
    inverseSurface = Color(0xffe3e9f5), inverseOnSurface = Color(0xff233048),
)

private val amoled = dark.copy(
    background = Color.Black, surface = Color.Black, surfaceContainerLowest = Color.Black,
    surfaceContainer = Color(0xff0e141d), surfaceContainerLow = Color(0xff080c12),
    surfaceContainerHigh = Color(0xff151d28), surfaceContainerHighest = Color(0xff202b3c),
    surfaceVariant = Color(0xff202b3c),
)

private val defaults = Typography()
private val agentTypography = defaults.copy(
    headlineLarge = defaults.headlineLarge.copy(fontWeight = FontWeight.SemiBold),
    headlineMedium = defaults.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
    headlineSmall = defaults.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
    titleLarge = defaults.titleLarge.copy(fontWeight = FontWeight.SemiBold),
    titleMedium = defaults.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    labelLarge = defaults.labelLarge.copy(fontWeight = FontWeight.SemiBold),
)
private val agentShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(30.dp),
)

@Composable
fun AgentTheme(mode: AgentThemeMode = AgentThemeMode.System, content: @Composable () -> Unit) {
    val colors = when (mode) {
        AgentThemeMode.System -> if (isSystemInDarkTheme()) dark else light
        AgentThemeMode.Light -> light
        AgentThemeMode.Dark -> dark
        AgentThemeMode.Amoled -> amoled
    }
    MaterialTheme(colorScheme = colors, shapes = agentShapes, typography = agentTypography, content = content)
}

@Composable
fun AgentPanel(
    modifier: Modifier = Modifier,
    accent: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        color = colors.surfaceContainerLow,
        contentColor = colors.onSurface,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        val fill = if (accent) Modifier.background(
            Brush.verticalGradient(listOf(colors.primary.copy(alpha = .12f), Color.Transparent)),
        ) else Modifier
        Column(fill.padding(AgentSpacing.panel), verticalArrangement = Arrangement.spacedBy(AgentSpacing.item),
            content = content)
    }
}
