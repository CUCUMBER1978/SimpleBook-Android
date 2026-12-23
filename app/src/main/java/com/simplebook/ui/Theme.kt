package com.simplebook.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// 主题色
val PrimaryTeal = Color(0xFF2E7D67)
val ExpenseRed = Color(0xFFE5484D)
val IncomeGreen = Color(0xFF2BB673)

private val Scheme = lightColorScheme(
    primary = PrimaryTeal,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD7EFE6),
    onPrimaryContainer = Color(0xFF0A3D2F),
    secondary = Color(0xFF4E7CF6),
    onSecondary = Color.White,
    background = Color(0xFFF6F7F4),
    onBackground = Color(0xFF191C1A),
    surface = Color.White,
    onSurface = Color(0xFF191C1A),
    surfaceVariant = Color(0xFFEDF0EC),
    onSurfaceVariant = Color(0xFF666D66),
    outline = Color(0xFFD8DDD7),
    error = ExpenseRed,
    onError = Color.White
)

@Composable
fun SimpleBookTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Scheme, content = content)
}
