package app.wuos.ui

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import app.wuos.remote.Kde
import app.wuos.remote.LiveText
import app.wuos.remote.Remote

/** The ⌨ buttons: the phone's keyboard asked for by hand (it also comes when the PC focuses a text field). */
@Stable
class KeyboardAsk {
    /** Asked by hand: stays up until closed (by hand, or put away). */
    var forced by mutableStateOf(false)
        private set
    /** Each « show it » (again, if it was put away). */
    var shows by mutableIntStateOf(0)
        private set
    var hides by mutableIntStateOf(0)
        private set

    fun open() { forced = true; shows++ }
    fun close() { forced = false; hides++ }
    /** The keyboard was put away by hand: no longer forced. */
    fun putAway() { forced = false }
}

/**
 * The phone's keyboard typing on the PC live, letter by letter (no « send »):
 * up while a text field is focused on the PC ([Remote.Link.textFocus]) or
 * while asked by hand ([ask]). Put it only where the picture is in sight,
 * not in game mode.
 */
@Composable
fun PcKeyboard(remote: Remote, link: Remote.Link, ask: KeyboardAsk) {
    if (link.textFocus || ask.forced) LiveField(remote, link, ask)
}

/** A field nobody sees, focused: what the keyboard does in it goes to the PC (see [LiveText]). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LiveField(remote: Remote, link: Remote.Link, ask: KeyboardAsk) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    val fresh = TextFieldValue(LiveText.SENTINEL, TextRange(LiveText.SENTINEL.length))
    var value by remember { mutableStateOf(fresh) }
    LaunchedEffect(ask.shows) { runCatching { focus.requestFocus() }; keyboard?.show() }
    // Only a « hide » asked while this field is here (one from before would hide it at once).
    val hidesBefore = remember { ask.hides }
    LaunchedEffect(ask.hides) { if (ask.hides != hidesBefore) keyboard?.hide() }
    DisposableEffect(Unit) { onDispose { keyboard?.hide() } }
    // Put away by hand (Back, the keyboard's own key): no longer forced; a new focus on the PC brings it back.
    val shown = WindowInsets.isImeVisible
    var seen by remember { mutableStateOf(false) }
    LaunchedEffect(shown) { if (shown) seen = true else if (seen) { seen = false; ask.putAway() } }

    BasicTextField(
        value,
        onValueChange = { new ->
            LiveText.edits(value.text, new.text).forEach { edit ->
                when (edit) {
                    LiveText.Edit.Back -> remote.key(link, Kde.Key.BACKSPACE)
                    LiveText.Edit.Enter -> remote.key(link, Kde.Key.ENTER)
                    is LiveText.Edit.Type -> remote.type(link, edit.text)
                }
            }
            // Always typing at the end; afresh when the sentinel was touched, a line ended, or it grew long.
            value = when {
                LiveText.reset(new.text) -> fresh
                new.selection.end != new.text.length -> new.copy(selection = TextRange(new.text.length))
                else -> new
            }
        },
        modifier = Modifier.size(1.dp).alpha(0f).focusRequester(focus),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
    )
}
