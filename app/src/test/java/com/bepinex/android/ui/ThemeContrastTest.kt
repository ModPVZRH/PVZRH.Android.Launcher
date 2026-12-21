package com.bepinex.android.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.bepinex.android.ui.screens.marketTagBackground
import com.bepinex.android.ui.theme.DarkFallbackColors
import com.bepinex.android.ui.theme.LightFallbackColors
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeContrastTest {
    private val themes = listOf(LightFallbackColors, DarkFallbackColors)

    @Test
    fun contentAndControlsAreReadableInBothThemes() {
        for (theme in themes) {
            assertReadable(theme.onPrimary, theme.primary)
            assertReadable(theme.onPrimaryContainer, theme.primaryContainer)
            for (background in listOf(theme.background, theme.surfaceContainerLow)) {
                assertReadable(theme.onSurface, background)
                assertReadable(theme.onSurfaceVariant, background)
                assertReadable(theme.primary, background)
                assertReadable(theme.error, background)
            }
        }
    }

    @Test
    fun remoteTagTintsCannotHideTheLabel() {
        // Black and white bound the luminance of every possible RGB tint.
        val tints = listOf(null, Color.Black, Color.White, Color.Yellow, Color.Green, Color.Transparent)
        for (theme in themes) {
            for (tint in tints) {
                assertReadable(theme.onSurface, marketTagBackground(tint, theme))
            }
        }
    }

    private fun assertReadable(text: Color, background: Color) {
        val a = text.luminance()
        val b = background.luminance()
        val contrast = (maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f)
        assertTrue("Contrast for $text on $background was $contrast", contrast >= 4.5f)
    }
}
