package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Brand Core
val IndigoPrimary = Color(0xFF2B46E5)
val IndigoPrimaryDark = Color(0xFF8FA4FF)
val IndigoDeep = Color(0xFF1E2E8A)
val IndigoContainerLight = Color(0xFFE5EAFF)
val IndigoContainerDark = Color(0xFF1E2A5E)

val TealSecondary = Color(0xFF0D9488)
val TealSecondaryDark = Color(0xFF5EEAD4)
val TealContainerLight = Color(0xFFD8F5F0)
val TealContainerDark = Color(0xFF123E3B)

val AmberTertiary = Color(0xFFD97706)
val AmberTertiaryDark = Color(0xFFFCD34D)
val AmberContainerLight = Color(0xFFFEF3C7)
val AmberContainerDark = Color(0xFF473109)

// Surfaces - Light
val LightBackground = Color(0xFFF6F7FC)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceVariant = Color(0xFFEDF0FA)
val LightOutline = Color(0xFFD8DDEE)
val LightTextPrimary = Color(0xFF111629)
val LightTextSecondary = Color(0xFF555E7A)

// Surfaces - Dark
val DarkBackground = Color(0xFF0E1220)
val DarkSurface = Color(0xFF161C30)
val DarkSurfaceVariant = Color(0xFF1F2740)
val DarkOutline = Color(0xFF2D3756)
val DarkTextPrimary = Color(0xFFEDF0FA)
val DarkTextSecondary = Color(0xFF9EA7C4)

// Semantic
val SuccessGreen = Color(0xFF16A34A)
val SuccessGreenDark = Color(0xFF4ADE80)
val DangerRed = Color(0xFFDC2626)
val DangerRedDark = Color(0xFFF87171)

data class SubjectColorToken(
    val accent: Color,
    val lightBg: Color,
    val darkBg: Color
)

object SubjectPalette {
    val tokens = listOf(
        SubjectColorToken(Color(0xFF2B46E5), Color(0xFFEEF2FF), Color(0xFF1E2854)), // Cobalt
        SubjectColorToken(Color(0xFF0D9488), Color(0xFFE6F7F5), Color(0xFF133A38)), // Teal
        SubjectColorToken(Color(0xFF7C3AED), Color(0xFFF3EEFF), Color(0xFF2D2152)), // Violet
        SubjectColorToken(Color(0xFFE11D48), Color(0xFFFFEEF2), Color(0xFF4A1B2A)), // Rose
        SubjectColorToken(Color(0xFF0284C7), Color(0xFFE8F5FE), Color(0xFF14354C)), // Sky
        SubjectColorToken(Color(0xFF059669), Color(0xFFE7F8F1), Color(0xFF123C2C)), // Emerald
        SubjectColorToken(Color(0xFFD97706), Color(0xFFFFF6E5), Color(0xFF423010)), // Amber (Break)
        SubjectColorToken(Color(0xFF64748B), Color(0xFFF1F5F9), Color(0xFF262F40))  // Slate (Free)
    )

    fun forIndex(index: Int): SubjectColorToken =
        tokens.getOrElse(index.coerceIn(0, tokens.lastIndex)) { tokens[0] }
}
