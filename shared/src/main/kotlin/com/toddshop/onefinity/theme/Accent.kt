package com.toddshop.onefinity.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * Accent colours for buttons, toggles, rings and highlights. Lavender is Material's default and stays the default.
 * Shared by the phone and Windows apps; [key] is what gets saved in settings.
 */
enum class Accent(val key: String, val label: String, val swatch: Color) {
    Lavender("lavender", "Lavender", Color(0xFFD0BCFF)),
    Blue("blue", "Blue", Color(0xFF8CC4FF)),
    Red("red", "Red", Color(0xFFFF8A80)),
    Orange("orange", "Orange", Color(0xFFFFA559)),
    DarkYellow("dark_yellow", "Dark yellow", Color(0xFFE0B020));

    fun scheme(dark: Boolean): ColorScheme = if (dark) darkScheme() else lightScheme()

    private fun darkScheme(): ColorScheme = when (this) {
        Lavender -> darkColorScheme()
        Blue -> darkColorScheme(
            primary = Color(0xFF8CC4FF), onPrimary = Color(0xFF00315C), primaryContainer = Color(0xFF004882),
            onPrimaryContainer = Color(0xFFD3E4FF), secondaryContainer = Color(0xFF2E4A6B), onSecondaryContainer = Color(0xFFD3E4FF),
            inversePrimary = Color(0xFF0061A6), surfaceTint = Color(0xFF8CC4FF),
        )
        Red -> darkColorScheme(
            primary = Color(0xFFFF8A80), onPrimary = Color(0xFF5F0006), primaryContainer = Color(0xFF8C0E12),
            onPrimaryContainer = Color(0xFFFFDAD6), secondaryContainer = Color(0xFF6A2E2A), onSecondaryContainer = Color(0xFFFFDAD6),
            inversePrimary = Color(0xFFB3261E), surfaceTint = Color(0xFFFF8A80),
        )
        Orange -> darkColorScheme(
            primary = Color(0xFFFFA559), onPrimary = Color(0xFF4A2200), primaryContainer = Color(0xFF6E3500),
            onPrimaryContainer = Color(0xFFFFDCC2), secondaryContainer = Color(0xFF654126), onSecondaryContainer = Color(0xFFFFDCC2),
            inversePrimary = Color(0xFF934B00), surfaceTint = Color(0xFFFFA559),
        )
        DarkYellow -> darkColorScheme(
            primary = Color(0xFFE0B020), onPrimary = Color(0xFF3B2F00), primaryContainer = Color(0xFF5A4700),
            onPrimaryContainer = Color(0xFFFFE08A), secondaryContainer = Color(0xFF5A4B1C), onSecondaryContainer = Color(0xFFFFE08A),
            inversePrimary = Color(0xFF795E00), surfaceTint = Color(0xFFE0B020),
        )
    }

    private fun lightScheme(): ColorScheme = when (this) {
        Lavender -> lightColorScheme()
        Blue -> lightColorScheme(
            primary = Color(0xFF0061A6), onPrimary = Color.White, primaryContainer = Color(0xFFD3E4FF),
            onPrimaryContainer = Color(0xFF001C38), secondaryContainer = Color(0xFFD3E4FF), onSecondaryContainer = Color(0xFF0E1D2E),
            inversePrimary = Color(0xFF8CC4FF), surfaceTint = Color(0xFF0061A6),
        )
        Red -> lightColorScheme(
            primary = Color(0xFFB3261E), onPrimary = Color.White, primaryContainer = Color(0xFFFFDAD6),
            onPrimaryContainer = Color(0xFF410002), secondaryContainer = Color(0xFFFFDAD6), onSecondaryContainer = Color(0xFF2C1512),
            inversePrimary = Color(0xFFFF8A80), surfaceTint = Color(0xFFB3261E),
        )
        Orange -> lightColorScheme(
            primary = Color(0xFF934B00), onPrimary = Color.White, primaryContainer = Color(0xFFFFDCC2),
            onPrimaryContainer = Color(0xFF301400), secondaryContainer = Color(0xFFFFDCC2), onSecondaryContainer = Color(0xFF2E1500),
            inversePrimary = Color(0xFFFFA559), surfaceTint = Color(0xFF934B00),
        )
        DarkYellow -> lightColorScheme(
            primary = Color(0xFF795E00), onPrimary = Color.White, primaryContainer = Color(0xFFFFE08A),
            onPrimaryContainer = Color(0xFF251A00), secondaryContainer = Color(0xFFF1E1B0), onSecondaryContainer = Color(0xFF231B04),
            inversePrimary = Color(0xFFE0B020), surfaceTint = Color(0xFF795E00),
        )
    }

    companion object {
        fun fromKey(key: String?): Accent = entries.firstOrNull { it.key == key } ?: Lavender
    }
}
