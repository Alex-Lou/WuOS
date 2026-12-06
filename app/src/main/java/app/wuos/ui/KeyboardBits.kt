package app.wuos.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.unit.dp
import app.wuos.keyboard.keyboardBackground
import app.wuos.keyboard.pawPrint

// What the keyboard takes from Personnaliser (moved here unchanged from CustomizeScreen.kt),
// so that WuPad (the keyboard on its own, wupad/) builds the same files without the rest of WuOS.

/** The main colours one can pick; a theme's own first. */
val ACCENTS = listOf(
    0xFFFF7D96, 0xFFF6B566, 0xFFFF8A65, 0xFFFF5C6C, 0xFFA86BFA, 0xFFC98BE0,
    0xFF5B8DEF, 0xFF36C7FF, 0xFF2DE2C0, 0xFF3DDC84, 0xFF7FC9B4, 0xFFF5D04C,
)

/** The bubbles' colours: the same, plus white, cream and night. */
val BUBBLE_COLORS = ACCENTS + listOf(0xFFFFFFFF, 0xFFF2E9DA, 0xFF2A2433, 0xFF0F141C)

/** The keyboard's backgrounds: nights, then lights, then the bright colours. */
internal val KEYBOARD_BACKGROUNDS = listOf(
    0xFF0F141C, 0xFF1B1530, 0xFF0B2A33, 0xFF12241A, 0xFF2A1410, 0xFF2E1733,
    0xFFFFFFFF, 0xFFF2E9DA, 0xFFFFF6F3, 0xFFF1EEF8, 0xFFD6E3E8, 0xFFDBE3D8,
) + ACCENTS

/** A style in small: three keys and the action key, on the keyboard's background. */
@Composable
internal fun MiniKeys(look: app.wuos.keyboard.KeyLook) {
    Canvas(Modifier.size(width = 64.dp, height = 40.dp).clip(RoundedCornerShape(8.dp)).drawBehind { keyboardBackground(look) }) {
        val w = size.width * 0.88f / 4.36f
        val h = size.height * 0.55f
        val top = (size.height - h) / 2
        val r = androidx.compose.ui.geometry.CornerRadius(4.dp.toPx())
        for (i in 0 until 4) {
            val x = size.width * 0.06f + i * w * 1.12f
            val action = i == 3
            val fill = if (action) look.action else if (i == 2) look.special else look.key
            drawRoundRect(fill, androidx.compose.ui.geometry.Offset(x, top), androidx.compose.ui.geometry.Size(w, h), r)
            if (action && look.actionGradient) drawRoundRect(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(look.action, look.special)), androidx.compose.ui.geometry.Offset(x, top), androidx.compose.ui.geometry.Size(w, h), r)
            look.glow?.let { drawRoundRect(it, androidx.compose.ui.geometry.Offset(x, top), androidx.compose.ui.geometry.Size(w, h), r, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx())) }
            val dot = if (action) look.actionText else look.text
            if (look.pad != null && i < 2) pawPrint(androidx.compose.ui.geometry.Offset(x, top), androidx.compose.ui.geometry.Size(w, h), look.pad)
            else drawCircle(dot, radius = 2.dp.toPx(), center = androidx.compose.ui.geometry.Offset(x + w / 2, top + h / 2))
        }
    }
}
