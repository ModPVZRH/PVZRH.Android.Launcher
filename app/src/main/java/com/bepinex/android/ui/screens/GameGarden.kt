package com.bepinex.android.ui.screens

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/** A static garden behind the game's readiness label. Keep the sprout at the trailing edge. */
@Composable
internal fun Modifier.gameGarden(): Modifier {
    val night = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return drawWithCache {
        val w = size.width
        val h = size.height
        val sky = Brush.verticalGradient(
            if (night) listOf(Color(0xFF152945), Color(0xFF487D85))
            else listOf(Color(0xFFA9E6DE), Color(0xFFFAF6C6))
        )
        val far = if (night) Color(0xFF315F69) else Color(0xFFACDB91)
        val meadow = if (night) Color(0xFF1F534D) else Color(0xFF67BC84)
        val near = if (night) Color(0xFF113F37) else Color(0xFF238467)
        val sun = if (night) Color(0xFFE5F8FF) else Color(0xFFFFF6C4)
        val radius = minOf(21.dp.toPx(), w * .075f)
        val center = Offset(w * .69f, 34.dp.toPx())
        val ridge = Path().apply {
            moveTo(0f, .6f * h)
            cubicTo(.35f * w, .2f * h, .4f * w, 1.1f * h, w, .43f * h)
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
        val field = Path().apply {
            moveTo(0f, .7f * h)
            cubicTo(.34f * w, 1.04f * h, .56f * w, .38f * h, w, .76f * h)
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
        val lawn = Path().apply {
            moveTo(0f, .88f * h)
            cubicTo(.27f * w, .71f * h, .4f * w, 1.08f * h, .68f * w, .84f * h)
            quadraticTo(.86f * w, .68f * h, w, .83f * h)
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
        // Draw the two leaves at a fixed aspect ratio even in split-screen.
        val sprout = Path().apply {
            moveTo(0f, 0f)
            quadraticTo(-4f, -22f, 9f, -35f)
            moveTo(1f, -17f)
            quadraticTo(-6f, -24f, -17f, -27f)
        }
        val right = Path().apply {
            moveTo(4f, -26f)
            cubicTo(-4f, -46f, 13f, -48f, 33f, -53f)
            cubicTo(31f, -33f, 25f, -19f, 4f, -26f)
        }
        val left = Path().apply {
            moveTo(-4f, -20f)
            cubicTo(-6f, -37f, -26f, -36f, -36f, -37f)
            cubicTo(-31f, -21f, -21f, -11f, -4f, -20f)
        }
        val leaf = if (night) Color(0xFF6FC797) else Color(0xFF227953)
        val stem = if (night) Color(0xFFB4E9BE) else Color(0xFF105B40)
        val unit = minOf(1.dp.toPx(), w / 285f, h / 92f)
        val mirror = layoutDirection == LayoutDirection.Rtl
        onDrawBehind {
            withTransform({
                if (mirror) scale(-1f, 1f)
            }) {
                drawRect(sky)
                drawCircle(sun.copy(alpha = .2f), radius * 1.42f, center)
                drawCircle(sun, radius, center)
                drawPath(ridge, far)
                drawPath(field, meadow)
                withTransform({
                    translate(w * .855f, h * .8f)
                    scale(unit, unit, Offset.Zero)
                }) {
                    drawPath(right, leaf)
                    drawPath(left, leaf)
                    drawPath(sprout, stem, style = Stroke(3f, cap = StrokeCap.Round))
                }
                drawPath(lawn, near)
                for (i in 1..12) {
                    val x = ((i * 37) % 100) * .01f * w
                    val y = if (night) ((i * 17) % 44 + 6) * .01f else .85f + (i % 4) * .035f
                    drawCircle(sun.copy(alpha = .75f), (1f + (i % 3) * .35f) * unit, Offset(x, y * h))
                }
            }
        }
    }
}
