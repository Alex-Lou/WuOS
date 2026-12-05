package app.wuos.ui

import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.Editable
import android.text.Html
import android.text.InputType
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.CharacterStyle
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import android.util.TypedValue
import android.view.ActionMode
import android.view.Gravity
import android.view.Menu
import android.view.MenuItem
import android.widget.EditText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.res.ResourcesCompat
import app.wuos.R
import java.util.Locale

/**
 * The message of a mail, with its look: bold, italic, underlined, struck,
 * highlighted, lists. Android's own text field underneath (it keeps styles on
 * the text as it is typed), read back as plain text and as HTML to send.
 * A style goes on the text selected; the same tool again takes it off.
 */
class RichEditor {
    private var view: EditText? = null

    /** What the message starts with (a draft taken up), put in when the field is made. */
    private var start: CharSequence = ""

    /** Starts the message with a draft: its HTML (its look comes back), else its plain [text]. */
    fun load(text: String, html: String) {
        start = if (html.isBlank()) text else {
            val t = android.text.SpannableStringBuilder(Html.fromHtml(html, Html.FROM_HTML_MODE_COMPACT))
            while (t.isNotEmpty() && t.last().isWhitespace()) t.delete(t.length - 1, t.length)
            // HTML keeps a colour without its softness: highlights made soft again, as the highlighters make them.
            t.getSpans(0, t.length, BackgroundColorSpan::class.java).forEach { b ->
                val a = t.getSpanStart(b); val e = t.getSpanEnd(b)
                t.removeSpan(b)
                t.setSpan(BackgroundColorSpan((b.backgroundColor and 0xFFFFFF) or 0x66000000), a, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            t
        }
    }

    /** Whether the message is being written (its frame lights up). */
    var focused by mutableStateOf(false)
        private set

    /** A word under the message when a tool cannot do anything yet; null otherwise. */
    var notice by mutableStateOf<String?>(null)
        private set

    fun text(): String = view?.text?.toString()?.trimEnd().orEmpty()

    /** The message as HTML; empty when nothing is written. */
    fun html(): String {
        val t = view?.text ?: return ""
        return if (t.isBlank()) "" else Html.toHtml(t, Html.TO_HTML_PARAGRAPH_LINES_CONSECUTIVE)
    }

    fun bold() = style(Typeface.BOLD)
    fun italic() = style(Typeface.ITALIC)
    fun underline() = toggle(UnderlineSpan::class.java, { true }, { UnderlineSpan() }) { UnderlineSpan() }
    fun strike() = toggle(StrikethroughSpan::class.java, { true }, { StrikethroughSpan() }) { StrikethroughSpan() }

    /** Highlights in [colour]; a highlight of another colour there gives way to it. */
    fun mark(colour: Long) {
        val c = colour.toInt()
        val (t, s, e) = selection() ?: return
        val others = t.getSpans(s, e, BackgroundColorSpan::class.java).filter { it.backgroundColor != c }
        others.forEach { cut(t, it, s, e) { o -> BackgroundColorSpan(o.backgroundColor) } }
        toggle(BackgroundColorSpan::class.java, { it.backgroundColor == c }, { BackgroundColorSpan(it.backgroundColor) }) { BackgroundColorSpan(c) }
    }

    /** « • » (or « 1. », « 2. »…) before each line selected, or the line of the cursor; again, they go. */
    fun list(numbered: Boolean) {
        val v = view ?: return
        val t = v.text
        val from = t.lastIndexOf('\n', (v.selectionStart - 1).coerceAtLeast(0)).let { if (v.selectionStart == 0 || it < 0) 0 else it + 1 }
        val to = t.indexOf('\n', v.selectionEnd.coerceAtLeast(0)).let { if (it < 0) t.length else it }
        val starts = buildList { add(from); for (i in from until to) if (t[i] == '\n') add(i + 1) }
        fun mark(i: Int) = if (numbered) "${i + 1}. " else "• "
        val on = starts.withIndex().all { (i, at) -> t.startsWith(mark(i), at) }
        // From the last line up, so the places of the others do not move.
        for ((i, at) in starts.withIndex().reversed()) {
            if (on) t.delete(at, at + mark(i).length) else t.insert(at, mark(i))
        }
        notice = null
    }

    /** The text selected changed by [change] (MAJUSCULES…), its look kept. */
    private fun recase(change: (String) -> String) {
        val v = view ?: return
        val t = v.text
        val s = minOf(v.selectionStart, v.selectionEnd)
        val e = maxOf(v.selectionStart, v.selectionEnd)
        if (s < 0 || s == e) return
        val looks = t.getSpans(s, e, CharacterStyle::class.java).map { Triple(it, t.getSpanStart(it), t.getSpanEnd(it)) to t.getSpanFlags(it) }
        val new = change(t.substring(s, e))
        t.replace(s, e, new)
        val moved = new.length - (e - s)
        looks.forEach { (span, flags) ->
            val (look, a, b) = span
            t.setSpan(look, a, (if (b >= e) b + moved else b).coerceIn(a, t.length), flags)
        }
        v.setSelection(s, s + new.length)
    }

    private fun style(kind: Int) = toggle(StyleSpan::class.java, { it.style == kind }, { StyleSpan(it.style) }) { StyleSpan(kind) }

    private fun selection(): Triple<Editable, Int, Int>? {
        val v = view ?: return null
        val s = minOf(v.selectionStart, v.selectionEnd)
        val e = maxOf(v.selectionStart, v.selectionEnd)
        if (s < 0 || s == e) { notice = "Sélectionne d'abord le texte à mettre en forme."; return null }
        notice = null
        return Triple(v.text, s, e)
    }

    /** The style [make] on the selection; where it is already, it goes instead (kept on what is outside the selection). */
    private fun <T : Any> toggle(kind: Class<T>, same: (T) -> Boolean, copy: (T) -> Any, make: () -> Any) {
        val (t, s, e) = selection() ?: return
        val found = t.getSpans(s, e, kind).filter(same)
        if (found.isEmpty()) t.setSpan(make(), s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        else found.forEach { cut(t, it, s, e, copy) }
    }

    /** Takes [span] off from [s] to [e], leaving it on what lies outside. */
    private fun <T : Any> cut(t: Editable, span: T, s: Int, e: Int, copy: (T) -> Any) {
        val a = t.getSpanStart(span)
        val b = t.getSpanEnd(span)
        t.removeSpan(span)
        if (a < s) t.setSpan(copy(span), a, s, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (b > e) t.setSpan(copy(span), e, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    @Composable
    fun View(modifier: Modifier) {
        val ink = Wu.text.toArgb()
        val muted = Wu.muted.toArgb()
        val accent = Wu.teal
        AndroidView(
            factory = { ctx ->
                object : EditText(ctx) {
                    override fun onSelectionChanged(selStart: Int, selEnd: Int) {
                        super.onSelectionChanged(selStart, selEnd)
                        if (selStart != selEnd) this@RichEditor.notice = null
                    }
                }.apply {
                    background = null
                    gravity = Gravity.TOP or Gravity.START
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                    setLineSpacing(0f, 1.3f)
                    typeface = ResourcesCompat.getFont(ctx, R.font.inter_regular)
                    val pad = (12 * resources.displayMetrics.density).toInt()
                    setPadding(pad, pad, pad, pad)
                    setHint("Écris ton message…")
                    setOnFocusChangeListener { _, has -> focused = has }
                    if (start.isNotEmpty()) setText(start)
                    // WuOS's words added to the menu of the text selected.
                    customSelectionActionModeCallback = object : ActionMode.Callback {
                        override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
                            menu.add(Menu.NONE, UPPER, 100, "MAJUSCULES")
                            menu.add(Menu.NONE, LOWER, 101, "minuscules")
                            menu.add(Menu.NONE, CAPITAL, 102, "Aa")
                            return true
                        }
                        override fun onPrepareActionMode(mode: ActionMode, menu: Menu) = false
                        override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
                            when (item.itemId) {
                                UPPER -> recase { it.uppercase(Locale.FRENCH) }
                                LOWER -> recase { it.lowercase(Locale.FRENCH) }
                                CAPITAL -> recase(::capitalStart)
                                else -> return false
                            }
                            mode.finish()
                            return true
                        }
                        override fun onDestroyActionMode(mode: ActionMode) {}
                    }
                    view = this
                }
            },
            update = { v ->
                v.setTextColor(ink)
                v.setHintTextColor(muted)
                v.highlightColor = accent.copy(alpha = 0.35f).toArgb()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    v.textCursorDrawable = GradientDrawable().apply {
                        setColor(accent.toArgb())
                        setSize((2 * v.resources.displayMetrics.density).toInt(), 0)
                    }
                }
            },
            modifier = modifier,
        )
        DisposableEffect(Unit) { onDispose { view = null } }
    }

    companion object {
        private const val UPPER = 0x5701
        private const val LOWER = 0x5702
        private const val CAPITAL = 0x5703

        /** The three highlighters: soft enough to read the text through, on a dark page and a light one. */
        val MARKERS = listOf(0x66F6C343L to "jaune", 0x6650D6A8L to "vert", 0x66FF7D96L to "rose")
    }
}
