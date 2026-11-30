package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Immutable
data class TelecomExtendedColors(
    val simAccent: Color,
    val simContainer: Color,
    val sipAccent: Color,
    val sipContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val callEnd: Color,
    val callEndContainer: Color,
    val cardElevated: Color
)

val LocalTelecomColors = staticCompositionLocalOf {
    TelecomExtendedColors(
        simAccent = EmeraldSim,
        simContainer = EmeraldContainerDark,
        sipAccent = ElectricCyan,
        sipContainer = CyanContainerDark,
        warning = AmberSignal,
        warningContainer = AmberContainerDark,
        callEnd = CrimsonEnd,
        callEndContainer = CrimsonContainerDark,
        cardElevated = ElevatedSlate
    )
}

private val DarkColorScheme = darkColorScheme(
    primary = ElectricCyan,
    onPrimary = OnCyanDark,
    primaryContainer = CyanContainerDark,
    onPrimaryContainer = ElectricCyan,
    secondary = EmeraldSim,
    onSecondary = OnEmeraldDark,
    secondaryContainer = EmeraldContainerDark,
    onSecondaryContainer = EmeraldSim,
    tertiary = AmberSignal,
    onTertiary = Color.Black,
    tertiaryContainer = AmberContainerDark,
    onTertiaryContainer = AmberSignal,
    background = MidnightBg,
    onBackground = TextPrimaryDark,
    surface = DeepOceanSurface,
    onSurface = TextPrimaryDark,
    surfaceVariant = SlateSurfaceVariant,
    onSurfaceVariant = TextSecondaryDark,
    outline = OutlineDark,
    error = CrimsonEnd,
    onError = Color.White,
    errorContainer = CrimsonContainerDark,
    onErrorContainer = CrimsonEnd
)

private val LightColorScheme = lightColorScheme(
    primary = DeepOceanCyan,
    onPrimary = OnCyanLight,
    primaryContainer = CyanContainerLight,
    onPrimaryContainer = DeepOceanCyan,
    secondary = EmeraldSimLight,
    onSecondary = Color.White,
    secondaryContainer = EmeraldContainerLight,
    onSecondaryContainer = EmeraldSimLight,
    tertiary = AmberSignalLight,
    onTertiary = Color.White,
    tertiaryContainer = AmberContainerLight,
    onTertiaryContainer = AmberSignalLight,
    background = FrostBg,
    onBackground = TextPrimaryLight,
    surface = PureWhiteSurface,
    onSurface = TextPrimaryLight,
    surfaceVariant = MistSurfaceVariant,
    onSurfaceVariant = TextSecondaryLight,
    outline = OutlineLight,
    error = CrimsonEndLight,
    onError = Color.White,
    errorContainer = CrimsonContainerLight,
    onErrorContainer = CrimsonEndLight
)

val TelecomShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun HACallingTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val extendedColors = if (darkTheme) {
        TelecomExtendedColors(
            simAccent = EmeraldSim,
            simContainer = EmeraldContainerDark,
            sipAccent = ElectricCyan,
            sipContainer = CyanContainerDark,
            warning = AmberSignal,
            warningContainer = AmberContainerDark,
            callEnd = CrimsonEnd,
            callEndContainer = CrimsonContainerDark,
            cardElevated = ElevatedSlate
        )
    } else {
        TelecomExtendedColors(
            simAccent = EmeraldSimLight,
            simContainer = EmeraldContainerLight,
            sipAccent = DeepOceanCyan,
            sipContainer = CyanContainerLight,
            warning = AmberSignalLight,
            warningContainer = AmberContainerLight,
            callEnd = CrimsonEndLight,
            callEndContainer = CrimsonContainerLight,
            cardElevated = PureWhiteSurface
        )
    }

    CompositionLocalProvider(LocalTelecomColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = TelecomShapes,
            content = content
        )
    }
}
