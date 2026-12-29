package app.jejak.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// Light — warm paper, deep teal ink, coral stamp
internal val Paper = Color(0xFFF6F1E7)
internal val CardCream = Color(0xFFFFFDF8)
internal val Ink = Color(0xFF1C2B28)
internal val SlateMuted = Color(0xFF5E6F6A)
internal val Teal = Color(0xFF0E7C66)
internal val TealDeep = Color(0xFF0A5245)
internal val TealMist = Color(0xFFD3EAE2)
internal val Coral = Color(0xFFE2573A)
internal val CoralSoft = Color(0xFFFBE1D8)
internal val Gold = Color(0xFFD9A441)
internal val LineBeige = Color(0xFFD8D2C4)
internal val LineSoft = Color(0xFFE9E3D6)

// Dark — pine night
internal val NightBg = Color(0xFF0E1715)
internal val NightCard = Color(0xFF16221F)
internal val NightInk = Color(0xFFEFEADF)
internal val NightMuted = Color(0xFFA9B8B1)
internal val NightTeal = Color(0xFF6FD1B8)
internal val NightCoral = Color(0xFFFF9A80)
internal val NightGold = Color(0xFFE6B65C)
internal val NightLine = Color(0xFF33443F)
internal val NightLineSoft = Color(0xFF263430)

val LightColors = lightColorScheme(
    primary = Teal,
    onPrimary = Color.White,
    primaryContainer = TealMist,
    onPrimaryContainer = Color(0xFF063A30),
    secondary = TealDeep,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE3EFEA),
    onSecondaryContainer = Color(0xFF0A3D34),
    tertiary = Coral,
    onTertiary = Color.White,
    tertiaryContainer = CoralSoft,
    onTertiaryContainer = Color(0xFF6B2413),
    background = Paper,
    onBackground = Ink,
    surface = CardCream,
    onSurface = Ink,
    surfaceVariant = Color(0xFFEFE9DC),
    onSurfaceVariant = SlateMuted,
    surfaceTint = Teal,
    surfaceContainerLowest = CardCream,
    surfaceContainerLow = Color(0xFFFAF6EE),
    surfaceContainer = Color(0xFFF3EEE3),
    surfaceContainerHigh = Color(0xFFEDE7DA),
    surfaceContainerHighest = Color(0xFFE6E0D2),
    inverseSurface = Color(0xFF2B3835),
    inverseOnSurface = Color(0xFFF5F1E8),
    inversePrimary = NightTeal,
    outline = LineBeige,
    outlineVariant = LineSoft,
    scrim = Color(0xFF000000),
    error = Color(0xFFB3261E),
    onError = Color.White,
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
)

val DarkColors = darkColorScheme(
    primary = NightTeal,
    onPrimary = Color(0xFF00382D),
    primaryContainer = Color(0xFF0B4A3E),
    onPrimaryContainer = Color(0xFFB9EFE0),
    secondary = Color(0xFF9ACFC2),
    onSecondary = Color(0xFF0C3A30),
    secondaryContainer = Color(0xFF1B463C),
    onSecondaryContainer = Color(0xFFC7EADF),
    tertiary = NightCoral,
    onTertiary = Color(0xFF5A1B0C),
    tertiaryContainer = Color(0xFF7A2E1B),
    onTertiaryContainer = Color(0xFFFFDAD0),
    background = NightBg,
    onBackground = NightInk,
    surface = NightCard,
    onSurface = NightInk,
    surfaceVariant = Color(0xFF1E2D29),
    onSurfaceVariant = NightMuted,
    surfaceTint = NightTeal,
    surfaceContainerLowest = Color(0xFF0A1210),
    surfaceContainerLow = Color(0xFF13201C),
    surfaceContainer = Color(0xFF1A2824),
    surfaceContainerHigh = Color(0xFF20312C),
    surfaceContainerHighest = Color(0xFF273B35),
    inverseSurface = Color(0xFFE4E9E3),
    inverseOnSurface = Color(0xFF283431),
    inversePrimary = Teal,
    outline = NightLine,
    outlineVariant = NightLineSoft,
    scrim = Color(0xFF000000),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
)

@Immutable
data class JejakExtraColors(
    val coral: Color,
    val onCoral: Color,
    val coralSoft: Color,
    val gold: Color,
    val onGold: Color,
    val teal: Color,
    val onTeal: Color,
    val tealSoft: Color,
    val success: Color,
    val mapStart: Color,
    val mapRoute: Color,
    val mapDest: Color,
    val mapUser: Color,
    val isDark: Boolean,
)

val LightExtras = JejakExtraColors(
    coral = Coral,
    onCoral = Color.White,
    coralSoft = CoralSoft,
    gold = Gold,
    onGold = Color(0xFF3D2A00),
    teal = Teal,
    onTeal = Color.White,
    tealSoft = TealMist,
    success = Color(0xFF1E8E5A),
    mapStart = Teal,
    mapRoute = Color(0xFF1D4ED8),
    mapDest = Coral,
    mapUser = Color(0xFF1F6FEB),
    isDark = false,
)

val DarkExtras = JejakExtraColors(
    coral = NightCoral,
    onCoral = Color(0xFF3D0F05),
    coralSoft = Color(0xFF4A1D12),
    gold = NightGold,
    onGold = Color(0xFF3B2A00),
    teal = NightTeal,
    onTeal = Color(0xFF00382D),
    tealSoft = Color(0xFF123A32),
    success = Color(0xFF5FD69A),
    mapStart = NightTeal,
    mapRoute = Color(0xFF4F7CFF),
    mapDest = NightCoral,
    mapUser = Color(0xFF6FA8FF),
    isDark = true,
)

val LocalJejakColors = staticCompositionLocalOf { LightExtras }
