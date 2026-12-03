package app.wuos.keyboard

import android.inputmethodservice.InputMethodService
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
 * font (read from WuOS's settings each time it opens). No correction, no
 * suggestion, nothing sent anywhere: it only types what is touched.
 */
class WuKeyboard : InputMethodService(), LifecycleOwner, SavedStateRegistryOwner {
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedState = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = savedState.savedStateRegistry

    private val state = KeyboardState()

    private val typist = object : Typist {
        override fun type(text: String) { currentInputConnection?.commitText(text, 1) }

        // A key event, not "delete one char": the app removes a whole emoji, or the selection.
        override fun delete() { sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL) }

        // The app's own action (Envoyer, Rechercher…) when it has one, else a new line.
        override fun enter() { sendKeyChar('\n') }

        override fun moveCursor(steps: Int) {
            val key = if (steps < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
            repeat(Math.abs(steps)) { sendDownUpKeyEvents(key) }
        }

        override fun before(): CharSequence = currentInputConnection?.getTextBeforeCursor(4, 0) ?: ""
    }

    override fun onCreate() {
        super.onCreate()
        savedState.performRestore(null)
        lifecycleRegistry.currentState = Lifecycle.State.RESUMED
    }

    override fun onDestroy() {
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
        applyLook(prefs)
        state.layout = prefs.keyboard
        val spanish = prefs.keyboard == Prefs.KeyboardLayout.QWERTY_ES
        val cls = info.inputType and InputType.TYPE_MASK_CLASS
        val variation = info.inputType and InputType.TYPE_MASK_VARIATION
        val numeric = cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE || cls == InputType.TYPE_CLASS_DATETIME
        val noCaps = variation in setOf(
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_URI, InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
        )
        state.autoCap = cls == InputType.TYPE_CLASS_TEXT && !noCaps
        if (!restarting) {
            state.emojis = false
            state.shift = KeyboardState.Shift.OFF
        }
        state.page = if (numeric) Keys.Page.NUMBERS else Keys.Page.LETTERS
        val action = info.imeOptions and EditorInfo.IME_MASK_ACTION
        val noAction = info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0 ||
            info.inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0
        state.enterIsAction = !noAction && action in setOf(
            EditorInfo.IME_ACTION_GO, EditorInfo.IME_ACTION_SEARCH, EditorInfo.IME_ACTION_SEND,
            EditorInfo.IME_ACTION_NEXT, EditorInfo.IME_ACTION_DONE,
        )
        state.enterLabel = if (!state.enterIsAction) "↵" else when (action) {
            EditorInfo.IME_ACTION_SEND -> if (spanish) "Enviar" else "Envoyer"
            EditorInfo.IME_ACTION_SEARCH -> if (spanish) "Buscar" else "Chercher"
            EditorInfo.IME_ACTION_NEXT -> if (spanish) "Siguiente" else "Suivant"
            EditorInfo.IME_ACTION_GO -> if (spanish) "Ir" else "Aller"
            else -> "OK"
        }
        state.refreshCaps(typist)
    }

    // The cursor moved (a tap in the text, or our own typing): a capital if a sentence starts there.
    override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        state.refreshCaps(typist)
    }
}
