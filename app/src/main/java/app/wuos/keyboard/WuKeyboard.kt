package app.wuos.keyboard

import android.inputmethodservice.InputMethodService
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import android.os.Build
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.InputMethodSubtype
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import app.wuos.home.JsonStore
import app.wuos.home.Prefs
import app.wuos.ui.applyLook

/**
 * "WuOS Clavier": the phone's keyboard, in every app, in WuOS's colours and
 * font (read from WuOS's settings each time it opens). No suggestion,
 * nothing sent anywhere: it types what is touched, and, if switched on in
 * Réglages, puts back a few forgotten accents and apostrophes ([Corrector]).
 */
class WuKeyboard : InputMethodService(), LifecycleOwner, SavedStateRegistryOwner {
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedState = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = savedState.savedStateRegistry

    private val state = KeyboardState()
    private val scope = kotlinx.coroutines.MainScope()
    private var noticeJob: kotlinx.coroutines.Job? = null

    /** The light corrector, for this field (Réglages → Clavier; never in passwords, addresses, numbers). */
    private var correct = false
    /** The last correction, put back by ⌫ typed just after: the word typed, and what was written instead. */
    private class Undo(val word: String, val written: String, val end: String)
    private var undo: Undo? = null
    /** The word put back by ⌫: not corrected again at the next space. */
    private var kept: String? = null

    private val typist = object : Typist {
        override fun type(text: String) {
            state.clip = null // typing: the 📋 bar goes
            val ic = currentInputConnection ?: return
            val ends = text.firstOrNull()?.let { it in Corrector.ENDS } == true
            val fix = if (correct && ends && state.layout == Prefs.KeyboardLayout.AZERTY && ic.getSelectedText(0).isNullOrEmpty()) {
                Corrector.fixLast(ic.getTextBeforeCursor(40, 0) ?: "", kept)
            } else null
            if (ends) kept = null
            if (fix == null) {
                undo = null
                ic.commitText(text, 1)
                return
            }
            ic.beginBatchEdit()
            ic.deleteSurroundingText(fix.word.length, 0)
            ic.commitText(fix.replacement + text, 1)
            ic.endBatchEdit()
            undo = Undo(fix.word, fix.replacement + text, text)
        }

        override fun stop() {
            undo = null
            val ic = currentInputConnection ?: return
            ic.beginBatchEdit()
            ic.deleteSurroundingText(1, 0)
            ic.commitText(". ", 1)
            ic.endBatchEdit()
        }

        override fun paste() {
            undo = null
            val text = clipboard()?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this@WuKeyboard)
            if (!text.isNullOrEmpty()) currentInputConnection?.commitText(text, 1)
            dismissClip()
            state.refreshCaps(this)
        }

        override fun dismissClip() {
            pastedAt = clipboard()?.primaryClip?.description?.timestamp ?: 0L
            state.clip = null
        }

        // A key event, not "delete one char": the app removes a whole emoji, or the selection.
        // Just after a correction: the word as it was typed comes back instead.
        override fun delete() {
            val u = undo
            undo = null
            val ic = currentInputConnection
            if (u != null && ic != null && ic.getTextBeforeCursor(u.written.length, 0)?.toString() == u.written) {
                ic.beginBatchEdit()
                ic.deleteSurroundingText(u.written.length, 0)
                ic.commitText(u.word + u.end, 1)
                ic.endBatchEdit()
                kept = u.word.lowercase()
                return
            }
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
        }

        // The app's own action (Envoyer, Rechercher…) when it has one, else a new line.
        override fun enter() { undo = null; sendKeyChar('\n') }

        override fun moveCursor(steps: Int) {
            undo = null
            val key = if (steps < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
            repeat(Math.abs(steps)) { sendDownUpKeyEvents(key) }
        }

        override fun before(): CharSequence = currentInputConnection?.getTextBeforeCursor(4, 0) ?: ""

        override fun newLine() { undo = null; currentInputConnection?.commitText("\n", 1) }

        // Only among WuOS Clavier's own languages, never to another keyboard.
        override fun chooseKeyboard() { imm()?.showInputMethodPicker() }

        override fun nextStyle() {
            val choice = KeyboardChoice.load(this@WuKeyboard)
            val next = KeyboardStyle.entries[(choice.style.ordinal + 1) % KeyboardStyle.entries.size]
            KeyboardChoice.save(this@WuKeyboard, choice.copy(style = next))
            state.style = next
            state.notice = next.label
            noticeJob?.cancel()
            noticeJob = scope.launch { delay(1500); state.notice = null }
        }

        override fun nextLanguage() {
            // One language only: 🌐 offers the other keyboards instead.
            if (!bothLanguages()) return chooseKeyboard()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                switchToNextInputMethod(true)
            } else {
                val token = window.window?.attributes?.token ?: return
                @Suppress("DEPRECATION")
                imm()?.switchToNextInputMethod(token, true)
            }
        }
    }

    private fun imm() = getSystemService(InputMethodManager::class.java)

    private fun clipboard() = getSystemService(android.content.ClipboardManager::class.java)

    /** A copy while the keyboard is open: the 📋 bar shows at once. */
    private val clipListener = android.content.ClipboardManager.OnPrimaryClipChangedListener { state.clip = freshClip() }

    /** The copy already pasted or hidden (its time): not offered again. */
    private var pastedAt = 0L

    /** A text copied less than 2 minutes ago, and not yet pasted or hidden: its first words for the 📋 bar. */
    private fun freshClip(): String? {
        val clip = runCatching { clipboard()?.primaryClip }.getOrNull() ?: return null
        val at = clip.description.timestamp
        if (clip.itemCount == 0 || at == pastedAt || System.currentTimeMillis() - at > 2 * 60_000) return null
        val text = clip.getItemAt(0).coerceToText(this)?.toString()?.trim().orEmpty()
        if (text.isEmpty()) return null
        // A password copied (the app says so): only dots.
        val sensitive = clip.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true
        return if (sensitive) "•••••" else text.replace(Regex("\\s+"), " ").take(40)
    }

    /** The letters of a language chosen in Android: Spanish QWERTY for Spanish, else AZERTY. */
    private fun layoutOf(subtype: InputMethodSubtype?): Prefs.KeyboardLayout {
        val tag = subtype?.languageTag?.takeIf { it.isNotEmpty() } ?: @Suppress("DEPRECATION") subtype?.locale.orEmpty()
        return if (tag.startsWith("es")) Prefs.KeyboardLayout.QWERTY_ES else Prefs.KeyboardLayout.AZERTY
    }

    /** Both languages on in Android: the 🌐 key is shown. */
    private fun bothLanguages(): Boolean {
        val imm = imm() ?: return false
        val me = imm.enabledInputMethodList.firstOrNull { it.packageName == packageName } ?: return false
        return imm.getEnabledInputMethodSubtypeList(me, true).size > 1
    }

    /** The editor's action key (Envoyer, Buscar…), in the keyboard's language. */
    private var action = EditorInfo.IME_ACTION_NONE

    private fun enterLabel() {
        val spanish = state.layout == Prefs.KeyboardLayout.QWERTY_ES
        state.enterLabel = if (!state.enterIsAction) "↵" else when (action) {
            EditorInfo.IME_ACTION_SEND -> if (spanish) "Enviar" else "Envoyer"
            EditorInfo.IME_ACTION_SEARCH -> if (spanish) "Buscar" else "Chercher"
            EditorInfo.IME_ACTION_NEXT -> if (spanish) "Siguiente" else "Suivant"
            EditorInfo.IME_ACTION_GO -> if (spanish) "Ir" else "Aller"
            else -> "OK"
        }
    }

    // The language changed (🌐, or in Android): its letters, its space bar, its words.
    override fun onCurrentInputMethodSubtypeChanged(newSubtype: InputMethodSubtype?) {
        super.onCurrentInputMethodSubtypeChanged(newSubtype)
        state.layout = layoutOf(newSubtype)
        enterLabel()
    }

    override fun onCreate() {
        // If the keyboard crashes, Android silently goes back to its own: keep the error for Réglages.
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                java.io.File(filesDir, app.wuos.system.Device.KEYBOARD_CRASH)
                    .writeText("${java.util.Date()}\n${android.util.Log.getStackTraceString(error).take(4000)}")
            }
            previous?.uncaughtException(thread, error)
        }
        super.onCreate()
        savedState.performRestore(null)
        clipboard()?.addPrimaryClipChangedListener(clipListener)
        lifecycleRegistry.currentState = Lifecycle.State.RESUMED
    }

    override fun onDestroy() {
        clipboard()?.removePrimaryClipChangedListener(clipListener)
        scope.cancel()
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        super.onDestroy()
    }

    override fun onCreateInputView(): View {
        // Compose needs these on the keyboard's window, as in an activity.
        window.window?.decorView?.let {
            it.setViewTreeLifecycleOwner(this)
            it.setViewTreeSavedStateRegistryOwner(this)
        }
        return ComposeView(this).apply {
            setViewTreeLifecycleOwner(this@WuKeyboard)
            setViewTreeSavedStateRegistryOwner(this@WuKeyboard)
            setContent { KeyboardUi(typist, state) }
        }
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        // WuOS's look, as chosen in Personnaliser (a small file, read each time the keyboard opens).
        val prefs = JsonStore(this, "prefs.json", Prefs.serializer()).load() ?: Prefs()
        // Its own colours if chosen (it runs in a process of its own: WuOS keeps its look).
        val choice = KeyboardChoice.load(this)
        applyLook(choice.theme?.let { prefs.copy(theme = it, accent = null, accent2 = null) } ?: prefs)
        state.style = choice.style
        state.clip = freshClip()
        state.layout = layoutOf(imm()?.currentInputMethodSubtype)
        state.globe = true // always there: another language, or (held) another keyboard
        val cls = info.inputType and InputType.TYPE_MASK_CLASS
        val variation = info.inputType and InputType.TYPE_MASK_VARIATION
        val numeric = cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE || cls == InputType.TYPE_CLASS_DATETIME
        val noCaps = variation in setOf(
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_URI, InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
        )
        state.autoCap = cls == InputType.TYPE_CLASS_TEXT && !noCaps
        // The app asks for no suggestions (a code, a name to type exactly): no correction either.
        val noSuggestions = info.inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS != 0
        correct = prefs.keyboardCorrect && cls == InputType.TYPE_CLASS_TEXT && !noCaps && !noSuggestions
        undo = null
        kept = null
        if (!restarting) {
            state.emojis = false
            state.shift = KeyboardState.Shift.OFF
        }
        state.page = if (numeric) Keys.Page.NUMBERS else Keys.Page.LETTERS
        action = info.imeOptions and EditorInfo.IME_MASK_ACTION
        val noAction = info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0 ||
            info.inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0
        state.enterIsAction = !noAction && action in setOf(
            EditorInfo.IME_ACTION_GO, EditorInfo.IME_ACTION_SEARCH, EditorInfo.IME_ACTION_SEND,
            EditorInfo.IME_ACTION_NEXT, EditorInfo.IME_ACTION_DONE,
        )
        enterLabel()
        state.refreshCaps(typist)
    }

    // The cursor moved (a tap in the text, or our own typing): a capital if a sentence starts there.
    override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        state.refreshCaps(typist)
    }
}
