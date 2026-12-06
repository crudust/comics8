package com.comics8.shared.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Shadcn Zinc Monochrome Palette: Pure Black, White, and Zinc Grayscale.
 */
object MonochromeTheme {
    val White = Color(0xFFFFFFFF)
    val Zinc50 = Color(0xFFFAFAFA)
    val Zinc100 = Color(0xFFF4F4F5)
    val Zinc200 = Color(0xFFE4E4E7)
    val Zinc300 = Color(0xFFD4D4D8)
    val Zinc400 = Color(0xFFA1A1AA)
    val Zinc500 = Color(0xFF71717A)
    val Zinc600 = Color(0xFF52525B)
    val Zinc700 = Color(0xFF3F3F46)
    val Zinc800 = Color(0xFF27272A)
    val Zinc900 = Color(0xFF18181B)
    val Zinc950 = Color(0xFF09090B)
    val PureBlack = Color(0xFF000000)
    val Gold = Color(0xFFFFB800)
    val Red500 = Color(0xFFEF4444)
    val Red950 = Color(0xFF450A0A)
    val Red200 = Color(0xFFFECACA)
}

val MonochromeColorScheme = darkColorScheme(
    primary = MonochromeTheme.White,
    onPrimary = MonochromeTheme.PureBlack,
    primaryContainer = MonochromeTheme.Zinc800,
    onPrimaryContainer = MonochromeTheme.White,
    secondary = MonochromeTheme.Zinc200,
    onSecondary = MonochromeTheme.PureBlack,
    secondaryContainer = MonochromeTheme.Zinc900,
    onSecondaryContainer = MonochromeTheme.Zinc50,
    tertiary = MonochromeTheme.Zinc300,
    onTertiary = MonochromeTheme.PureBlack,
    background = MonochromeTheme.PureBlack,
    onBackground = MonochromeTheme.Zinc50,
    surface = MonochromeTheme.PureBlack,
    onSurface = MonochromeTheme.Zinc50,
    surfaceVariant = MonochromeTheme.Zinc900,
    onSurfaceVariant = MonochromeTheme.Zinc400,
    surfaceContainerLowest = MonochromeTheme.PureBlack,
    surfaceContainerLow = MonochromeTheme.Zinc950,
    surfaceContainer = MonochromeTheme.Zinc950,
    surfaceContainerHigh = MonochromeTheme.Zinc900,
    surfaceContainerHighest = MonochromeTheme.Zinc800,
    outline = MonochromeTheme.Zinc700,
    outlineVariant = MonochromeTheme.Zinc800,
    error = MonochromeTheme.Red500,
    onError = MonochromeTheme.PureBlack,
    errorContainer = MonochromeTheme.Red950,
    onErrorContainer = MonochromeTheme.Red200,
    inverseSurface = MonochromeTheme.Zinc100,
    inverseOnSurface = MonochromeTheme.Zinc950,
    inversePrimary = MonochromeTheme.Zinc600,
    scrim = MonochromeTheme.PureBlack,
)

val ComicsShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(16.dp),
)

@Immutable
data class ComicsExtendedColors(
    val favorite: Color = MonochromeTheme.Gold,
    val borderSubtle: Color = MonochromeTheme.Zinc800.copy(alpha = 0.25f),
    val borderDefault: Color = MonochromeTheme.Zinc800.copy(alpha = 0.35f),
    val borderStrong: Color = MonochromeTheme.Zinc700.copy(alpha = 0.6f),
    val divider: Color = MonochromeTheme.Zinc800.copy(alpha = 0.3f),
    val cardSurface: Color = MonochromeTheme.Zinc900,
    val cardSurfaceSubtle: Color = MonochromeTheme.Zinc900.copy(alpha = 0.55f),
    val cardSurfaceMuted: Color = MonochromeTheme.Zinc900.copy(alpha = 0.35f),
    val fieldBackground: Color = MonochromeTheme.PureBlack.copy(alpha = 0.6f),
    val selectedContainer: Color = MonochromeTheme.Zinc800.copy(alpha = 0.5f),
    val selectedBorder: Color = MonochromeTheme.White.copy(alpha = 0.4f),
    val dangerSurface: Color = MonochromeTheme.Red950.copy(alpha = 0.55f),
    val dangerBorder: Color = MonochromeTheme.Red500.copy(alpha = 0.45f),
    val infoSurface: Color = MonochromeTheme.Zinc800.copy(alpha = 0.55f),
    val infoBorder: Color = MonochromeTheme.Zinc700.copy(alpha = 0.5f),
    val overlayBar: Color = MonochromeTheme.Zinc950.copy(alpha = 0.94f),
    val overlayScrimChip: Color = MonochromeTheme.Zinc950.copy(alpha = 0.86f),
    val toastSurface: Color = MonochromeTheme.Zinc100.copy(alpha = 0.94f),
    val toastContent: Color = MonochromeTheme.Zinc950,
)

@Immutable
data class ComicsExtendedShapes(
    val badge: Shape = RoundedCornerShape(6.dp),
    val compactControl: Shape = RoundedCornerShape(8.dp),
    val control: Shape = RoundedCornerShape(10.dp),
    val input: Shape = RoundedCornerShape(10.dp),
    val menu: Shape = RoundedCornerShape(10.dp),
    val card: Shape = RoundedCornerShape(12.dp),
    val dialog: Shape = RoundedCornerShape(16.dp),
    val pill: Shape = RoundedCornerShape(20.dp),
)

@Immutable
data class ComicsDimens(
    val borderWidth: Dp = 1.dp,
    val selectedBorderWidth: Dp = 1.5.dp,
    val dialogIconSize: Dp = 22.dp,
    val buttonIconSize: Dp = 16.dp,
    val compactButtonIconSize: Dp = 14.dp,
    val compactButtonHeight: Dp = 32.dp,
    val cardPadding: Dp = 16.dp,
    val screenPadding: Dp = 16.dp,
    val sectionSpacing: Dp = 16.dp,
)

val LocalExtendedColors = staticCompositionLocalOf { ComicsExtendedColors() }
val LocalExtendedShapes = staticCompositionLocalOf { ComicsExtendedShapes() }
val LocalDimens = staticCompositionLocalOf { ComicsDimens() }

object AppTheme {
    val colors: ComicsExtendedColors
        @Composable
        @ReadOnlyComposable
        get() = LocalExtendedColors.current

    val shapes: ComicsExtendedShapes
        @Composable
        @ReadOnlyComposable
        get() = LocalExtendedShapes.current

    val dimens: ComicsDimens
        @Composable
        @ReadOnlyComposable
        get() = LocalDimens.current
}

@Composable
fun ComicsTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalExtendedColors provides ComicsExtendedColors(),
        LocalExtendedShapes provides ComicsExtendedShapes(),
        LocalDimens provides ComicsDimens(),
    ) {
        MaterialTheme(
            colorScheme = MonochromeColorScheme,
            shapes = ComicsShapes,
            content = content,
        )
    }
}
