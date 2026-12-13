package com.mistbell.tavern.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// 色值写成具名常量：detekt 的 MagicNumber 不放过 Color(0xFF...) 字面量，而且常量名就是这张色板的说明。
private const val LIGHT_PRIMARY = 0xFF35584B
private const val LIGHT_SECONDARY = 0xFF9A563C
private const val LIGHT_BACKGROUND = 0xFFF4F2EA
private const val LIGHT_INK = 0xFF252C28
private const val LIGHT_SURFACE = 0xFFFFFEFA
private const val LIGHT_SURFACE_VARIANT = 0xFFE9E8DF
private const val LIGHT_ON_SURFACE_VARIANT = 0xFF59645D
private const val LIGHT_OUTLINE = 0xFFBCC2B8

private const val DARK_PRIMARY = 0xFFB3D0BE
private const val DARK_ON_PRIMARY = 0xFF1D382C
private const val DARK_SECONDARY = 0xFFE0B29C
private const val DARK_ON_SECONDARY = 0xFF48291D
private const val DARK_BACKGROUND = 0xFF171D19
private const val DARK_INK = 0xFFE3E7DF
private const val DARK_SURFACE = 0xFF202722
private const val DARK_SURFACE_VARIANT = 0xFF36423A
private const val DARK_ON_SURFACE_VARIANT = 0xFFC0C9C0
private const val DARK_OUTLINE = 0xFF829087

private val TavernColors =
    lightColorScheme(
        primary = Color(LIGHT_PRIMARY),
        onPrimary = Color.White,
        secondary = Color(LIGHT_SECONDARY),
        onSecondary = Color.White,
        background = Color(LIGHT_BACKGROUND),
        onBackground = Color(LIGHT_INK),
        surface = Color(LIGHT_SURFACE),
        onSurface = Color(LIGHT_INK),
        surfaceVariant = Color(LIGHT_SURFACE_VARIANT),
        onSurfaceVariant = Color(LIGHT_ON_SURFACE_VARIANT),
        outline = Color(LIGHT_OUTLINE),
    )

private val TavernDarkColors =
    darkColorScheme(
        primary = Color(DARK_PRIMARY),
        onPrimary = Color(DARK_ON_PRIMARY),
        secondary = Color(DARK_SECONDARY),
        onSecondary = Color(DARK_ON_SECONDARY),
        background = Color(DARK_BACKGROUND),
        onBackground = Color(DARK_INK),
        surface = Color(DARK_SURFACE),
        onSurface = Color(DARK_INK),
        surfaceVariant = Color(DARK_SURFACE_VARIANT),
        onSurfaceVariant = Color(DARK_ON_SURFACE_VARIANT),
        outline = Color(DARK_OUTLINE),
    )

@Composable
fun MistbellTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) TavernDarkColors else TavernColors,
        content = content,
    )
}
