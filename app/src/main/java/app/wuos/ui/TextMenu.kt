package app.wuos.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import java.util.Locale

/**
 * WuOS's own menu for text selected, in place of Android's: our colours, our
 * words, and what Android does not offer (MAJUSCULES, minuscules, a capital
 * at the start). Every text of WuOS drawn with Compose gets it (fields and
 * texts one can select); given by [WuTheme].
 */
class WuTextToolbar : TextToolbar {
    /** What the menu can do now; null when it is hidden. */
    class Menu(val rect: Rect, val copy: (() -> Unit)?, val paste: (() -> Unit)?, val cut: (() -> Unit)?, val all: (() -> Unit)?)

    var menu by mutableStateOf<Menu?>(null)
        private set

    override val status get() = if (menu != null) TextToolbarStatus.Shown else TextToolbarStatus.Hidden

    override fun showMenu(
        rect: Rect, onCopyRequested: (() -> Unit)?, onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?, onSelectAllRequested: (() -> Unit)?,
    ) {
        menu = Menu(rect, onCopyRequested, onPasteRequested, onCutRequested, onSelectAllRequested)
    }

    override fun hide() { menu = null }
}

/**
 * The text selected, changed by [change] in its field: cut, changed, pasted
 * back where it was (a field gives no other way to change its text from a
 * menu); the clipboard is put back as it was.
 */
private fun recase(menu: WuTextToolbar.Menu, clipboard: ClipboardManager, change: (String) -> String) {
    val cut = menu.cut ?: return
    val paste = menu.paste ?: return
    val before = clipboard.getText()
    cut()
    val selected = clipboard.getText()?.text ?: return
    clipboard.setText(AnnotatedString(change(selected)))
    paste()
    before?.let { clipboard.setText(it) }
}

/** « Bonjour à tous » from « bONJOUR À TOUS ». */
internal fun capitalStart(text: String) = text.lowercase(Locale.FRENCH).replaceFirstChar { it.titlecase(Locale.FRENCH) }

/** Gives WuOS's menu to [content], and draws it over the text selected. */
@Composable
fun WuTextMenu(content: @Composable () -> Unit) {
    val bar = remember { WuTextToolbar() }
    val clipboard = LocalClipboardManager.current
    CompositionLocalProvider(LocalTextToolbar provides bar) { content() }
    val menu = bar.menu ?: return
    Popup(popupPositionProvider = Above(menu.rect), properties = PopupProperties(focusable = false)) {
        val shape = RoundedCornerShape(8.dp)
        Column(
            Modifier.widthIn(max = 360.dp).shadow(10.dp, shape).clip(shape).background(Wu.elev2).border(1.dp, Wu.line, shape),
        ) {
            Row(Modifier.height(IntrinsicSize.Min)) {
                val items = listOfNotNull(
                    menu.cut?.let { "Couper" to it }, menu.copy?.let { "Copier" to it },
                    menu.paste?.let { "Coller" to it }, menu.all?.let { "Tout" to it },
                )
                items.forEachIndexed { i, (word, run) ->
                    if (i > 0) Box(Modifier.fillMaxHeight().width(1.dp).background(Wu.line))
                    Item(word) { run() }
                }
            }
            // Only where the text can be changed (a field), with something selected.
            if (menu.cut != null && menu.paste != null) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(Wu.line))
                Row(Modifier.height(IntrinsicSize.Min)) {
                    Item("MAJUSCULES", accent = true) { recase(menu, clipboard) { it.uppercase(Locale.FRENCH) } }
                    Box(Modifier.fillMaxHeight().width(1.dp).background(Wu.line))
                    Item("minuscules", accent = true) { recase(menu, clipboard) { it.lowercase(Locale.FRENCH) } }
                    Box(Modifier.fillMaxHeight().width(1.dp).background(Wu.line))
                    Item("Aa", accent = true) { recase(menu, clipboard, ::capitalStart) }
                }
            }
        }
    }
}

@Composable
private fun Item(word: String, accent: Boolean = false, onClick: () -> Unit) {
    Text(
        word, color = if (accent) Wu.teal else Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1,
        modifier = Modifier.clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 11.dp),
    )
}

/** Over the text selected, centred on it; under it when there is no room above. Kept inside the screen. */
private class Above(private val rect: Rect) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val gap = 12
        val left = anchorBounds.left + rect.center.x.toInt() - popupContentSize.width / 2
        val x = left.coerceIn(gap, (windowSize.width - popupContentSize.width - gap).coerceAtLeast(gap))
        val above = anchorBounds.top + rect.top.toInt() - popupContentSize.height - gap
        val y = if (above >= gap) above else anchorBounds.top + rect.bottom.toInt() + gap * 3
        return IntOffset(x, y)
    }
}
