package com.boxkey.vault.ui.theme

import androidx.compose.ui.graphics.Color
import com.boxkey.vault.data.MarathonTheme
import com.boxkey.vault.data.UiStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarathonThemeTest {

    @Test
    fun uiStyle_containsClassicAndMarathon() {
        assertEquals(listOf(UiStyle.CLASSIC, UiStyle.MARATHON), UiStyle.entries)
    }

    @Test
    fun marathonTheme_containsAllFiveOfficialPalettesInOrder() {
        assertEquals(
            listOf(
                MarathonTheme.VOLT,
                MarathonTheme.ETHER,
                MarathonTheme.STANDBY,
                MarathonTheme.ALARM,
                MarathonTheme.SPEC
            ),
            MarathonTheme.entries
        )
    }

    @Test
    fun marathonPalettes_matchOfficialHexTokensAndDarkPolarity() {
        val volt = marathonPaletteOf(MarathonTheme.VOLT)
        assertTrue(volt.isDark)
        assertEquals(Color(0xFF090A0D), volt.background)
        assertEquals(Color(0xFFC5F82A), volt.accent)
        assertEquals(Color(0xFF8B5CF6), volt.accentSecondary)
        assertEquals(Color(0xFFC5F82A), volt.crtAccent)

        val ether = marathonPaletteOf(MarathonTheme.ETHER)
        assertTrue(ether.isDark)
        assertEquals(Color(0xFF070C14), ether.background)
        assertEquals(Color(0xFF45A2FF), ether.accent)
        assertEquals(Color(0xFF2EE6C5), ether.accentSecondary)

        val standby = marathonPaletteOf(MarathonTheme.STANDBY)
        assertTrue(standby.isDark)
        assertEquals(Color(0xFF0B1020), standby.background)
        assertEquals(Color(0xFF6C9CFF), standby.accent)

        val alarm = marathonPaletteOf(MarathonTheme.ALARM)
        assertTrue(alarm.isDark)
        assertEquals(Color(0xFF0C0B0E), alarm.background)
        assertEquals(Color(0xFFFF5470), alarm.accent)
        assertEquals(Color(0xFFD6F848), alarm.accentSecondary)

        val spec = marathonPaletteOf(MarathonTheme.SPEC)
        assertFalse(spec.isDark)
        assertEquals(Color(0xFFF3F4F0), spec.background)
        assertEquals(Color(0xFF121418), spec.accent)
        assertEquals(Color(0xFFC5F82A), spec.onAccent)
        // SPEC 纸白主题在黑底 CRT 点阵视口中必须提升为酸性伏特高光，绝不能用黑墨绘制在黑底上
        assertEquals(Color(0xFFC5F82A), spec.crtAccent)
        assertNotEquals(spec.accent, spec.crtAccent)
    }

    @Test
    fun marathonTheme_isDarkFlagConsistentWithResolvedPalette() {
        MarathonTheme.entries.forEach { theme ->
            assertEquals(
                "isDark mismatch for $theme",
                theme.isDark,
                marathonPaletteOf(theme).isDark
            )
        }
    }
}
