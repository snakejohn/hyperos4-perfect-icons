package com.hyperos4.perfecticons.ui.theme

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

private val HyperOs4LightColors = lightColorScheme(
    primary = Color(0xFF1D63ED),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDBE7FF),
    secondary = Color(0xFF3E5F90),
    background = Color(0xFFF3F6FC),
    surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFE7EEF9),
)

private val HyperOs4DarkColors = darkColorScheme(
    primary = Color(0xFF7AA7FF),
    onPrimary = Color(0xFF002D6F),
    primaryContainer = Color(0xFF163D80),
    secondary = Color(0xFFA9C7F5),
    background = Color(0xFF0D111A),
    surface = Color(0xFF151C29),
    surfaceVariant = Color(0xFF1F293B),
)

@Composable
fun HyperOs4PerfectIconsTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> HyperOs4DarkColors
        else -> HyperOs4LightColors
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content,
    )
}

/**
 * 澎湃OS 4 柔光玻璃质感卡片：半透明表面 + 1dp 顶部微光描边
 */
@Composable
fun SoftGlassCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val isDark = isSystemInDarkTheme()
    val containerColor = if (isDark) {
        MaterialTheme.colorScheme.surface.copy(alpha = 0.78f)
    } else {
        MaterialTheme.colorScheme.surface.copy(alpha = 0.90f)
    }
    val borderColor = if (isDark) Color.White.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.85f)

    Card(
        modifier = modifier,
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(1.dp, borderColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        content()
    }
}
