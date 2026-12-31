package com.simplebook.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simplebook.R

internal val LocalNightMode = staticCompositionLocalOf { true }

val SiteBackground @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.background
val SiteSurface @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.surface
val SiteRaised @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.surfaceVariant
val SiteLine @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.outlineVariant
val SiteText @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onSurface
val SiteMuted @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onSurfaceVariant
val SiteQuiet @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.outline
val ActionAccent @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.primary
val AccentInk @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onPrimary
val ExpenseRed @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.error
val IncomeGreen @Composable @ReadOnlyComposable get() = ActionAccent

val LedgerFont = FontFamily(
    Font(R.font.ledger_text, FontWeight.Normal),
    Font(R.font.ledger_bold, FontWeight.SemiBold)
)
val AmountFont = FontFamily(Font(R.font.amount_bold, FontWeight.Bold))

internal val NightScheme = darkColorScheme(
    primary = Color(0xFF6CE5C3), onPrimary = Color(0xFF05251D),
    primaryContainer = Color(0xFF153A32), onPrimaryContainer = Color(0xFF6CE5C3),
    secondary = Color(0xFF6CE5C3), onSecondary = Color(0xFF05251D),
    secondaryContainer = Color(0xFF20242B), onSecondaryContainer = Color(0xFFF5F7F9),
    background = Color(0xFF090B0E), onBackground = Color(0xFFF5F7F9),
    surface = Color(0xFF14171C), onSurface = Color(0xFFF5F7F9), surfaceTint = Color.Transparent,
    surfaceVariant = Color(0xFF20242B), onSurfaceVariant = Color(0xFFA0A7B2),
    outline = Color(0xFF858D9B), outlineVariant = Color(0xFF26292F),
    error = Color(0xFFFF8C82), onError = Color(0xFF090B0E)
)

internal val DayScheme = lightColorScheme(
    primary = Color(0xFF00745D), onPrimary = Color.White,
    primaryContainer = Color(0xFFCDF4E8), onPrimaryContainer = Color(0xFF00513F),
    secondary = Color(0xFF00745D), onSecondary = Color.White,
    secondaryContainer = Color(0xFFE7EEEF), onSecondaryContainer = Color(0xFF17232B),
    background = Color(0xFFF3F6F7), onBackground = Color(0xFF17232B),
    surface = Color.White, onSurface = Color(0xFF17232B), surfaceTint = Color.Transparent,
    surfaceVariant = Color(0xFFE7EEEF), onSurfaceVariant = Color(0xFF52616C),
    surfaceContainerHigh = Color.White,
    outline = Color(0xFF657380), outlineVariant = Color(0xFFD8E1E4),
    error = Color(0xFFB73535), onError = Color.White
)

private fun ledgerStyle(size: Int, line: Int, bold: Boolean = false) = TextStyle(
    fontFamily = LedgerFont,
    fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
    fontSize = size.sp, lineHeight = line.sp, letterSpacing = 0.sp
)

private val typography = Typography(
    displayLarge = ledgerStyle(48, 56, true), displayMedium = ledgerStyle(40, 48, true),
    displaySmall = ledgerStyle(34, 42, true), headlineLarge = ledgerStyle(30, 39, true),
    headlineMedium = ledgerStyle(26, 35, true), headlineSmall = ledgerStyle(21, 30, true),
    titleLarge = ledgerStyle(19, 28, true), titleMedium = ledgerStyle(16, 23, true),
    titleSmall = ledgerStyle(14, 21, true), bodyLarge = ledgerStyle(16, 24),
    bodyMedium = ledgerStyle(14, 21), bodySmall = ledgerStyle(12, 18),
    labelLarge = ledgerStyle(14, 20, true), labelMedium = ledgerStyle(12, 18, true),
    labelSmall = ledgerStyle(11, 16, true)
)

private val shapes = Shapes(
    small = RoundedCornerShape(10.dp), medium = RoundedCornerShape(15.dp),
    large = RoundedCornerShape(20.dp), extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun SimpleBookTheme(nightMode: Boolean, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalNightMode provides nightMode) {
        MaterialTheme(
            colorScheme = if (nightMode) NightScheme else DayScheme,
            typography = typography, shapes = shapes, content = content
        )
    }
}
