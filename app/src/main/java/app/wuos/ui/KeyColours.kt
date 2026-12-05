package app.wuos.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.wuos.keyboard.KeyLook
import app.wuos.keyboard.keyboardBackground
import app.wuos.keyboard.pawPrint

/** A small keyboard: four rows of keys on its background. */
@Composable
internal fun KeysPreview(look: KeyLook, modifier: Modifier = Modifier, height: androidx.compose.ui.unit.Dp = 132.dp) {
    Canvas(modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(if (height < 80.dp) 8.dp else 14.dp)).drawBehind { keyboardBackground(look) }) {
        val gap = (if (height < 80.dp) 2.dp else 4.dp).toPx()
        val rowH = (size.height - gap * 5) / 4
        val r = CornerRadius(5.dp.toPx())
        val unit = (size.width - gap * 11) / 10
        fun key(x: Float, row: Int, w: Float, fill: Color, ink: Color) {
            val top = gap + row * (rowH + gap)
            // « Patounes »: the letter keys as round bubbles with their paw.
            val paw = look.pad != null && fill == look.key && row < 3
            drawRoundRect(fill, Offset(x, top), Size(w, rowH), if (paw) CornerRadius(minOf(w, rowH) * 0.42f) else r)
            if (paw) pawPrint(Offset(x, top), Size(w, rowH), look.pad!!)
            else drawCircle(ink.copy(alpha = 0.8f), (if (height < 80.dp) 1.dp else 2.dp).toPx(), Offset(x + w / 2, top + rowH / 2))
        }
        for (i in 0 until 10) key(gap + i * (unit + gap), 0, unit, look.key, look.text)
        for (i in 0 until 9) key(gap + unit / 2 + i * (unit + gap), 1, unit, look.key, look.text)
        val wide = unit * 1.5f + gap / 2
        key(gap, 2, wide, look.special, look.specialText)
        for (i in 0 until 7) key(gap + wide + gap + i * (unit + gap), 2, unit, look.key, look.text)
        key(size.width - gap - wide, 2, wide, look.special, look.specialText)
        key(gap, 3, wide, look.special, look.specialText)
        key(gap * 2 + wide, 3, size.width - wide * 2 - gap * 4, look.key, look.text)
        key(size.width - gap - wide, 3, wide, look.action, look.actionText)
    }
}
