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
private const val LIGHT_OUTLINE_VARIANT = 0xFFD5D9CF
private const val LIGHT_SURFACE_CONTAINER = 0xFFF7F5EE
private const val LIGHT_SURFACE_CONTAINER_HIGH = 0xFFF1EFE6
private const val LIGHT_SURFACE_DIM = 0xFFE4E2D9
private const val LIGHT_PRIMARY_CONTAINER = 0xFFD6E5DA
private const val LIGHT_ON_PRIMARY_CONTAINER = 0xFF1D382C
private const val LIGHT_SECONDARY_CONTAINER = 0xFFF2DCCD
private const val LIGHT_ON_SECONDARY_CONTAINER = 0xFF48291D
private const val LIGHT_TERTIARY = 0xFF6B5B3E
private const val LIGHT_TERTIARY_CONTAINER = 0xFFF3E3C4
private const val LIGHT_ON_TERTIARY_CONTAINER = 0xFF3E3118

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
private const val DARK_OUTLINE_VARIANT = 0xFF414B44
private const val DARK_SURFACE_CONTAINER_LOWEST = 0xFF121713
private const val DARK_SURFACE_CONTAINER_LOW = 0xFF1B211C
private const val DARK_SURFACE_CONTAINER_HIGH = 0xFF2A322C
private const val DARK_SURFACE_BRIGHT = 0xFF3A443D
private const val DARK_PRIMARY_CONTAINER = 0xFF2F4A3C
private const val DARK_SECONDARY_CONTAINER = 0xFF5A3A2A
private const val DARK_TERTIARY = 0xFFD6C39A
private const val DARK_ON_TERTIARY = 0xFF3E3118
private const val DARK_TERTIARY_CONTAINER = 0xFF54462B
private const val DARK_ON_TERTIARY_CONTAINER = 0xFFF3E3C4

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
        outlineVariant = Color(LIGHT_OUTLINE_VARIANT),
        // Card、Surface、菜单这些组件默认吃 surfaceContainer 系列和几个 container 角色。
        // 不给它们赋值，lightColorScheme() 会拿 Material 3 的基线紫色补齐，整屏卡片都偏紫。
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = Color(LIGHT_SURFACE),
        surfaceContainer = Color(LIGHT_SURFACE_CONTAINER),
        surfaceContainerHigh = Color(LIGHT_SURFACE_CONTAINER_HIGH),
        surfaceContainerHighest = Color(LIGHT_SURFACE_VARIANT),
        surfaceDim = Color(LIGHT_SURFACE_DIM),
        surfaceBright = Color(LIGHT_SURFACE),
        primaryContainer = Color(LIGHT_PRIMARY_CONTAINER),
        onPrimaryContainer = Color(LIGHT_ON_PRIMARY_CONTAINER),
        secondaryContainer = Color(LIGHT_SECONDARY_CONTAINER),
        onSecondaryContainer = Color(LIGHT_ON_SECONDARY_CONTAINER),
        tertiary = Color(LIGHT_TERTIARY),
        onTertiary = Color.White,
        tertiaryContainer = Color(LIGHT_TERTIARY_CONTAINER),
        onTertiaryContainer = Color(LIGHT_ON_TERTIARY_CONTAINER),
        inverseSurface = Color(LIGHT_INK),
        inverseOnSurface = Color(LIGHT_BACKGROUND),
        inversePrimary = Color(DARK_PRIMARY),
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
        outlineVariant = Color(DARK_OUTLINE_VARIANT),
        surfaceContainerLowest = Color(DARK_SURFACE_CONTAINER_LOWEST),
        surfaceContainerLow = Color(DARK_SURFACE_CONTAINER_LOW),
        surfaceContainer = Color(DARK_SURFACE),
        surfaceContainerHigh = Color(DARK_SURFACE_CONTAINER_HIGH),
        surfaceContainerHighest = Color(DARK_SURFACE_VARIANT),
        surfaceDim = Color(DARK_BACKGROUND),
        surfaceBright = Color(DARK_SURFACE_BRIGHT),
        primaryContainer = Color(DARK_PRIMARY_CONTAINER),
        onPrimaryContainer = Color(DARK_PRIMARY),
        secondaryContainer = Color(DARK_SECONDARY_CONTAINER),
        onSecondaryContainer = Color(DARK_SECONDARY),
        tertiary = Color(DARK_TERTIARY),
        onTertiary = Color(DARK_ON_TERTIARY),
        tertiaryContainer = Color(DARK_TERTIARY_CONTAINER),
        onTertiaryContainer = Color(DARK_ON_TERTIARY_CONTAINER),
        inverseSurface = Color(DARK_INK),
        inverseOnSurface = Color(DARK_BACKGROUND),
        inversePrimary = Color(LIGHT_PRIMARY),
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
