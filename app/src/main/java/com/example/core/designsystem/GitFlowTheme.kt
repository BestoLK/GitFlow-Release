package com.example.core.designsystem

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R

val SpaceGroteskFamily = FontFamily(Font(R.font.space_grotesk, FontWeight.Normal))
val InterFamily = FontFamily(Font(R.font.inter, FontWeight.Normal))
val JetBrainsMonoFamily = FontFamily(Font(R.font.jetbrains_mono, FontWeight.Normal))

@Immutable
data class GitFlowExtendedColors(
  val canvas: Color,
  val surfaceSubtle: Color,
  val surfaceElevated: Color,
  val border: Color,
  val borderStrong: Color,
  val added: Color,
  val addedBg: Color,
  val removed: Color,
  val removedBg: Color,
  val modified: Color,
  val modifiedBg: Color,
  val branch: Color,
  val branchBg: Color,
  val textMuted: Color,
  val diffHunkBg: Color,
)

private val DarkExtendedColors =
  GitFlowExtendedColors(
    canvas = Color(0xFF0B0F14),
    surfaceSubtle = Color(0xFF121821),
    surfaceElevated = Color(0xFF18202C),
    border = Color(0xFF243042),
    borderStrong = Color(0xFF33435B),
    added = Color(0xFF34D399),
    addedBg = Color(0x2234D399),
    removed = Color(0xFFF87171),
    removedBg = Color(0x22F87171),
    modified = Color(0xFFFBBF24),
    modifiedBg = Color(0x22FBBF24),
    branch = Color(0xFFA78BFA),
    branchBg = Color(0x22A78BFA),
    textMuted = Color(0xFF8B9AB0),
    diffHunkBg = Color(0x1E38BDF8),
  )

private val LightExtendedColors =
  GitFlowExtendedColors(
    canvas = Color(0xFFF6F8FA),
    surfaceSubtle = Color(0xFFFFFFFF),
    surfaceElevated = Color(0xFFF0F4F8),
    border = Color(0xFFD0D7DE),
    borderStrong = Color(0xFFAFB8C1),
    added = Color(0xFF059669),
    addedBg = Color(0x1E059669),
    removed = Color(0xFFDC2626),
    removedBg = Color(0x1EDC2626),
    modified = Color(0xFFD97706),
    modifiedBg = Color(0x1ED97706),
    branch = Color(0xFF7C3AED),
    branchBg = Color(0x1E7C3AED),
    textMuted = Color(0xFF57606A),
    diffHunkBg = Color(0x180284C7),
  )

val LocalGitFlowColors = staticCompositionLocalOf { DarkExtendedColors }

private val DarkColorScheme =
  darkColorScheme(
    primary = Color(0xFF38BDF8),
    onPrimary = Color(0xFF062130),
    primaryContainer = Color(0xFF11354A),
    onPrimaryContainer = Color(0xFFBAE6FD),
    secondary = Color(0xFF34D399),
    onSecondary = Color(0xFF052E1E),
    secondaryContainer = Color(0xFF0F3B2B),
    onSecondaryContainer = Color(0xFFA7F3D0),
    tertiary = Color(0xFFA78BFA),
    onTertiary = Color(0xFF211347),
    background = Color(0xFF0B0F14),
    onBackground = Color(0xFFE6EDF3),
    surface = Color(0xFF121821),
    onSurface = Color(0xFFE6EDF3),
    surfaceVariant = Color(0xFF18202C),
    onSurfaceVariant = Color(0xFF9FB0C7),
    outline = Color(0xFF243042),
    outlineVariant = Color(0xFF1C2635),
    error = Color(0xFFF87171),
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF4C1D1D),
    onErrorContainer = Color(0xFFFECACA),
  )

private val LightColorScheme =
  lightColorScheme(
    primary = Color(0xFF0284C7),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE0F2FE),
    onPrimaryContainer = Color(0xFF0C4A6E),
    secondary = Color(0xFF059669),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD1FAE5),
    onSecondaryContainer = Color(0xFF064E3B),
    tertiary = Color(0xFF7C3AED),
    onTertiary = Color.White,
    background = Color(0xFFF6F8FA),
    onBackground = Color(0xFF1F2328),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1F2328),
    surfaceVariant = Color(0xFFF0F4F8),
    onSurfaceVariant = Color(0xFF57606A),
    outline = Color(0xFFD0D7DE),
    outlineVariant = Color(0xFFE5EAF0),
    error = Color(0xFFDC2626),
    onError = Color.White,
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D),
  )

val GitFlowTypography =
  Typography(
    headlineLarge =
      TextStyle(
        fontFamily = SpaceGroteskFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.5).sp,
      ),
    headlineMedium =
      TextStyle(
        fontFamily = SpaceGroteskFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.3).sp,
      ),
    titleMedium =
      TextStyle(
        fontFamily = SpaceGroteskFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
      ),
    bodyLarge =
      TextStyle(
        fontFamily = InterFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp,
      ),
    bodyMedium =
      TextStyle(
        fontFamily = InterFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 13.5.sp,
        lineHeight = 20.sp,
      ),
    labelLarge =
      TextStyle(
        fontFamily = InterFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
      ),
    labelMedium =
      TextStyle(
        fontFamily = JetBrainsMonoFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
      ),
    labelSmall =
      TextStyle(
        fontFamily = JetBrainsMonoFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 11.sp,
        lineHeight = 15.sp,
      ),
  )

val GitFlowShapes =
  Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(8.dp),
    large = RoundedCornerShape(10.dp),
    extraLarge = RoundedCornerShape(14.dp),
  )

@Composable
fun GitFlowTheme(
  darkTheme: Boolean = true,
  content: @Composable () -> Unit,
) {
  val scheme = if (darkTheme) DarkColorScheme else LightColorScheme
  val extended = if (darkTheme) DarkExtendedColors else LightExtendedColors
  CompositionLocalProvider(LocalGitFlowColors provides extended) {
    MaterialTheme(
      colorScheme = scheme,
      typography = GitFlowTypography,
      shapes = GitFlowShapes,
      content = content,
    )
  }
}

object GitFlowPalette {
  val colors: GitFlowExtendedColors
    @Composable get() = LocalGitFlowColors.current
}
