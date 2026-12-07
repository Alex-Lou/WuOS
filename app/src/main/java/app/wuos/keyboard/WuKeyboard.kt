package app.wuos.keyboard

import android.inputmethodservice.InputMethodService
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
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
 * font (read from WuOS's settings each time it opens). Nothing sent
 * anywhere: it types what is touched, and, if switched on in Réglages, puts
 * back forgotten accents and apostrophes ([Corrector], [Speller]) and
 * proposes, above the keys, the word meant when one seems mistyped.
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
            val started = System.nanoTime()
            try { typeNow(text) } finally { slow("Une touche", started, 40) }
            if (kaoHere && state.proposal == null) lookKaomoji()
        }

        override fun pickKaomoji(choice: String) {
            val offer = state.kaomoji ?: return
            state.kaomoji = null
            val ic = currentInputConnection ?: return
            // Only if the text is still as it was (the cursor not moved meanwhile).
            if (ic.getTextBeforeCursor(offer.typed.length, 0)?.toString() != offer.typed) return
            own = true
            justBefore = null
            undo = null
            ic.beginBatchEdit()
            ic.deleteSurroundingText(offer.typed.length, 0)
            ic.commitText(choice + if (offer.spaced(choice)) " " else "", 1)
            ic.endBatchEdit()
            state.refreshCaps(this)
        }

        private fun typeNow(text: String) {
            forgetProposal(keepEnding = true) // the next letter: the proposal goes (the last word's correction still comes)
            val ic = currentInputConnection ?: return
            own = true
            val ends = text.firstOrNull()?.let { it in Corrector.ENDS } == true
            // Each question to the app waits for it (slow when it is busy): the selection is known from onUpdateSelection.
            val french = correct && state.layout == Prefs.KeyboardLayout.AZERTY && !selecting
            // Known from our own last letter (nothing moved since), else asked once.
            val before = if (french) justBefore ?: ic.getTextBeforeCursor(40, 0) ?: "" else ""
            // At a space or a mark: the hand list first (ça, j'ai…), then the accents with only one way.
            val word = if (french) lastWord(if (ends) before else "$before$text") else null
            // A word the person uses (learned): never corrected.
            val known = word != null && learned.knows(word)
            var fix = if (french && ends && !known) Corrector.fixLast(before, kept) else null
            if (fix == null && ends && !known && word != null && word.lowercase() != kept) speller?.accents(word)?.let { fix = Corrector.Fix(word, it) }
            val prev = word?.let { Learned.wordBefore(if (ends) before else "$before$text", it) }
            val wasKept = kept
            if (ends) kept = null
            val done = fix
            if (done == null) {
                undo = null
                if (ends && word != null) learn(word, prev)
                ic.commitText(text, 1)
                if (french) { justBefore = "$before$text".takeLast(48); fresh = true }
                // Words joined by a full stop (the key beside the space bar): spaces proposed.
                val run = if (french && ends) before.toString().takeLastWhile { it.isLetter() || it == '.' } else ""
                val spaced = if ('.' in run.trimStart('.')) speller?.spaces(run.trimStart('.')) else null
                if (spaced != null) { state.proposal = Proposal(run.trimStart('.'), listOf(spaced), text); return }
                // Not a word (and, while typed, no word starts so): a proposal, not written.
                if (word != null && word.lowercase() != wasKept) propose(word, if (ends) text else null, prev, if (ends) before.dropLast(word.length).toString() else null)
                return
            }
            ic.beginBatchEdit()
            ic.deleteSurroundingText(done.word.length, 0)
            ic.commitText(done.replacement + text, 1)
            ic.endBatchEdit()
            justBefore = (before.dropLast(done.word.length).toString() + done.replacement + text).takeLast(48)
            fresh = true
            undo = Undo(done.word, done.replacement + text, text)
        }

        override fun accept(word: String) {
            val p = state.proposal ?: return
            forgetProposal()
            val ic = currentInputConnection ?: return
            val end = p.end ?: ""
            val typed = p.typed + end
            // Only if the text is still as it was (the cursor not moved meanwhile).
            if (ic.getTextBeforeCursor(typed.length, 0)?.toString() != typed) return
            if (p.after.isNotEmpty() && ic.getTextAfterCursor(p.after.length, 0)?.toString() != p.after) return
            // A space after the word chosen, always (as on an iPhone): after a mark typed with it (« , »)
            // too, and after a word touched in the text. Not when a space or a mark already follows it.
            val next = ic.getTextAfterCursor(p.after.length + 1, 0)?.getOrNull(p.after.length)
            val wanted = when {
                p.touched -> " "
                p.end == null -> " "
                p.end.last().isWhitespace() -> p.end
                else -> p.end + " "
            }
            val after = if (wanted.endsWith(" ") && next != null && (next.isWhitespace() || next in ".,;:!?)…")) wanted.dropLast(1) else wanted
            own = true
            justBefore = null
            ic.beginBatchEdit()
            ic.deleteSurroundingText(typed.length, p.after.length)
            ic.commitText(word + after, 1)
            ic.endBatchEdit()
            // Chosen by a tap: ⌫ just after erases letters of it, the word typed does not come back.
            undo = null
            // The word typed was a slip (not when it was a word, put in agreement); the one chosen follows the word before.
            val whole = p.typed + p.after
            if (speller?.isWord(whole) != true) learned.slip(whole)
            val prev = ic.getTextBeforeCursor(40 + word.length + after.length, 0)?.dropLast(after.length)
                ?.let { Learned.wordBefore(it, word.substringBefore(' ')) }
            if (prev != null && word.none { it == ' ' || it == '.' }) learned.pair(prev, word)
            state.refreshCaps(this)
        }

        override fun stop() {
            own = true
            justBefore = null
            undo = null
            forgetProposal()
            val ic = currentInputConnection ?: return
            ic.beginBatchEdit()
            ic.deleteSurroundingText(1, 0)
            ic.commitText(". ", 1)
            ic.endBatchEdit()
        }

        override fun paste(id: Long) {
            val copy = copies.firstOrNull { it.at == id } ?: return
            own = true
            justBefore = null
            undo = null
            forgetProposal()
            currentInputConnection?.commitText(copy.text, 1)
            forget(copy)
            state.refreshCaps(this)
        }

        override fun dismissClip(id: Long) {
            copies.firstOrNull { it.at == id }?.let { forget(it) }
        }

        // A key event, not "delete one char": the app removes a whole emoji, or the selection.
        // Just after a correction: the word as it was typed comes back instead.
        override fun delete() {
            justBefore = null
            forgetProposal()
            val u = undo
            undo = null
            val ic = currentInputConnection
            if (u != null && ic != null && ic.getTextBeforeCursor(u.written.length, 0)?.toString() == u.written) {
                ic.beginBatchEdit()
                ic.deleteSurroundingText(u.written.length, 0)
                ic.commitText(u.word + u.end, 1)
                ic.endBatchEdit()
                kept = u.word.lowercase()
                if (correct) learned.kept(u.word)
                own = true
                return
            }
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
        }

        // The app's own action (Envoyer, Rechercher…) when it has one, else a new line.
        override fun enter() { own = true; justBefore = null; undo = null; forgetProposal(); sendKeyChar('\n') }

        override fun moveCursor(steps: Int) {
            own = false
            justBefore = null
            undo = null
            forgetProposal()
            val key = if (steps < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
            repeat(Math.abs(steps)) { sendDownUpKeyEvents(key) }
        }

        // Just after typing, the text is already known (no question to the app); else asked.
        override fun before(): CharSequence = justBefore?.takeLast(4)
            ?: currentInputConnection?.getTextBeforeCursor(4, 0) ?: ""

        // The word being typed (French AZERTY with the corrector on, as for the corrections): "" otherwise.
        override fun wordSoFar(): String {
            if (!(correct && state.layout == Prefs.KeyboardLayout.AZERTY && !selecting)) return ""
            val before = justBefore ?: currentInputConnection?.getTextBeforeCursor(40, 0) ?: return ""
            return lastWord(before) ?: ""
        }

        // The person's own words first (their names: never pushed away), then the dictionary.
        // Where this person really touches the letters (learned here, kept on the phone).
        override val touchModel: TouchModel get() = touch

        override fun likely(start: String): Int? {
            val s = speller ?: return null
            if (learned.starts(start)) return 20
            return s.prefixWeight(start)
        }

        override fun newLine() { own = true; justBefore = null; undo = null; forgetProposal(); currentInputConnection?.commitText("\n", 1) }

        override fun openSettings() {
            state.tuning = false
            requestHideSelf(0)
            runCatching {
                // The app the keyboard comes with (WuOS, or WuPad on its own): its own screen, at its keyboard settings.
                val open = packageManager.getLaunchIntentForPackage(packageName) ?: return@runCatching
                startActivity(open.putExtra(EXTRA_KEYBOARD_SETTINGS, true).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }

        // Only among WuOS Clavier's own languages, never to another keyboard.
        override fun chooseKeyboard() { imm()?.showInputMethodPicker() }

        override fun nextStyle() {
            val choice = KeyboardChoice.load(this@WuKeyboard)
            val styles = KeyboardStyle.shown
            val next = styles[(styles.indexOf(choice.style) + 1) % styles.size]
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

    /** The French words (read once, in the background, the first time the corrector is on). */
    @Volatile private var speller: Speller? = null
    /** The agreements (« ils mange » → mangent), read with the words. */
    @Volatile private var grammar: Grammar? = null
    private var reading = false
    private var proposing: kotlinx.coroutines.Job? = null

    /** Text is selected in the field (told by onUpdateSelection: not asked at each letter). */
    private var selecting = false
    /**
     * The text before the cursor (its last 48 letters) as our own typing left
     * it: kept while nothing else moves the cursor, so a letter does not ask
     * the app again and again (each question waits for the app).
     */
    private var justBefore: String? = null
    /** [justBefore] was just written by our own letter: the selection change that follows is ours. */
    private var fresh = false
    /** The app being typed in (its package), for the journal. */
    private var editor = ""
    private var lastSlowAt = 0L

    /** Too slow (more than [limitMs]): one line in Dash's journal (at most every 30 s; never what is typed). */
    private fun slow(what: String, started: Long, limitMs: Long) {
        val ms = (System.nanoTime() - started) / 1_000_000
        if (ms <= limitMs) return
        val now = System.currentTimeMillis()
        if (now - lastSlowAt < 30_000) return
        lastSlowAt = now
        val text = "$what : $ms ms" + if (editor.isNotEmpty()) " (dans $editor)" else ""
        // The keyboard runs in a process of its own: through WuOS's journal provider, off the main thread.
        // Inside WuOS only (WuPad, the keyboard on its own, keeps nothing of the kind).
        if (packageName != "app.wuos") return
        Thread {
            runCatching {
                contentResolver.call(
                    android.net.Uri.parse("content://app.wuos.journal"), "log", null,
                    android.os.Bundle().apply { putString("level", "WARN"); putString("text", "Clavier — $text") },
                )
            }
        }.start()
    }

    private fun readWords() {
        if (speller != null || reading) return
        reading = true
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            speller = runCatching { assets.open("fr_words.txt").bufferedReader().use { Speller.read(it) } }.getOrNull()
            grammar = runCatching { assets.open("fr_forms.txt").bufferedReader().use { Grammar.read(it) } }.getOrNull()
            reading = false
        }
    }

    /** Where the finger landed on each letter, learned by an older keyboard: its file is removed once. */
    private var oldFingerGone = false

    /** The person's words and pairs (Learned), read with the dictionary; written when the keyboard closes. */
    private val learned = Learned()
    /**
     * Where this person really touches the letters: read off the main thread, again only when its
     * file changed (« Réapprendre ma frappe » in Réglages deletes it), kept when a field is left.
     */
    private val touch = TouchModel()
    @Volatile private var touchAt = -1L
    private fun touchFile() = java.io.File(filesDir, TouchModel.FILE)

    private fun readTouch() {
        val file = touchFile()
        val at = if (file.exists()) file.lastModified() else 0L
        if (at == touchAt) return
        touchAt = at
        scope.launch(kotlinx.coroutines.Dispatchers.IO) { touch.replaceWith(TouchModel.load(file)) }
    }

    private fun saveTouch() {
        touch.settle()
        if (!touch.dirty) return
        val file = touchFile()
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            touch.save(file)
            touchAt = file.lastModified()
        }
    }
    @Volatile private var learnedAt = -1L
    private fun learnedFile() = java.io.File(filesDir, Learned.FILE)

    /** Read again if Réglages changed it (a word forgotten) since. */
    private fun readLearned() {
        val file = learnedFile()
        val at = if (file.exists()) file.lastModified() else 0L
        if (at == learnedAt) return
        learnedAt = at
        scope.launch(kotlinx.coroutines.Dispatchers.IO) { learned.replaceWith(Learned.load(file)) }
    }

    private fun saveLearned() {
        if (!learned.dirty) return
        val file = learnedFile()
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            learned.save(file)
            learnedAt = file.lastModified()
        }
    }

    /**
     * A word ended (space or mark) and left as typed: its pair. Not in the dictionary: counted
     * only once its correction is looked for and none sure is found (see [propose]), never before.
     */
    private fun learn(word: String, prev: String?) {
        val s = speller ?: return
        if (!s.isWord(word) && !learned.knows(word)) return
        if (prev != null && (s.isWord(prev) || learned.knows(prev))) learned.pair(prev, word)
    }

    /** MemoChat's kaomoji: on for this field (Réglages › Clavier, a text that is not a password), and their list. */
    private var kaoHere = false
    @Volatile private var kaoData: Kaomoji.Data? = null
    private var kaoLoading = false

    /** The kaomoji for what was just typed, on the bar (looked for on the phone only). */
    private fun lookKaomoji() {
        val data = kaoData ?: return
        // Known from our own last letter when it is (no question to the app), else asked once.
        val before = justBefore?.toString() ?: currentInputConnection?.getTextBeforeCursor(40, 0)?.toString() ?: return
        state.kaomoji = Kaomoji.offer(data, before, cybwuji = editor in Kaomoji.CYB_APPS)
    }

    /** Its list, once (the APK's copy or the newer one kept), and the server's newer one at most once a day. */
    private fun readKaomoji() {
        if (kaoLoading) return
        kaoLoading = true
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            if (kaoData == null) kaoData = Kaomoji.load(this@WuKeyboard)
            Kaomoji.refresh(this@WuKeyboard)?.let { kaoData = it }
            kaoLoading = false
        }
    }

    private fun forgetProposal(keepEnding: Boolean = false) {
        state.kaomoji = null
        proposing?.cancel()
        proposing = null
        if (!keepEnding) { ending?.cancel(); ending = null }
        around?.cancel()
        around = null
        state.proposal = null
    }

    /**
     * Looks (in the background) for the words meant by [word]; shown above the
     * keys if there are. Just after it ([end]): also its agreement with the
     * words [before] it (« ils mange » → mangent), first.
     */
    private fun propose(word: String, end: String?, prev: String? = null, before: String? = null) {
        val s = speller ?: return
        if (word.length < 2) return
        // Still being typed, and some word starts so: wait for the end of it.
        if (end == null && s.startsAWord(word)) return
        val g = grammar.takeIf { end != null && before != null }
        // A word, and no agreement to check: nothing to look for.
        if (g == null && s.isWord(word)) return
        // A word ended: its search goes on while the next one is typed (typing fast, it was lost), one at a time.
        if (end != null) ending?.cancel()
        val job = scope.launch {
            // Typing fast inside a word: wait for a short pause (each letter would start it all again).
            if (end == null) delay(50)
            val started = System.nanoTime()
            var sure: String? = null
            val found = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                val agreed = if (g != null && before != null) g.fix(before, word) else null
                // The word ended with a plain slip (« jje » → je): written at once, as on an iPhone.
                // One search for both (the sure word, else the proposals); stopped as soon as the next letter comes.
                if (end != null && agreed == null && !s.isWord(word)) {
                    val (surely, found) = s.guess(word, prev, learned, 3) { isActive }
                    sure = surely
                    if (surely != null) emptyList() else (listOfNotNull(agreed) + found).distinct().take(3)
                } else (listOfNotNull(agreed) + s.proposals(word, prev, learned, 3) { isActive }).distinct().take(3)
            }
            slow("Correction cherchée (mot de ${word.length} lettres)", started, 250)
            // Left as typed (no sure correction), not a dictionary word: counted towards learning it.
            if (end != null && sure == null && !s.isWord(word) && !learned.knows(word)) learned.typed(word)
            // Letters of the next word typed meanwhile (only those: no other space, no cursor moved).
            val ahead = if (end != null) typedSince(word + end) ?: return@launch else ""
            sure?.let { fixed ->
                if (ahead.isNotEmpty()) { fixBehind(word, end!!, fixed, ahead); return@launch }
                state.proposal = Proposal(word, listOf(fixed), end)
                typist.accept(fixed)
                // ⌫ just after: the word as it was typed comes back (and stays).
                val written = fixed + if (end!!.last().isWhitespace()) end else "$end "
                undo = Undo(word, written, end)
                return@launch
            }
            if (found.isEmpty() || ahead.isNotEmpty()) return@launch
            state.proposal = Proposal(word, found, end)
        }
        if (end != null) ending = job else proposing = job
    }

    /** The search for the word just ended, not stopped by the next letters. */
    private var ending: kotlinx.coroutines.Job? = null

    /**
     * The letters typed after [typed] (« bonjour » then « mo »: "mo"), "" if none, or null
     * when the text is not that any more (another space, ⌫, the cursor moved).
     */
    private fun typedSince(typed: String): String? {
        if (selecting) return null
        val before = currentInputConnection?.getTextBeforeCursor(typed.length + 32, 0)?.toString() ?: return null
        val i = before.lastIndexOf(typed)
        if (i < 0 || (i > 0 && before[i - 1].isLetter())) return null
        val ahead = before.substring(i + typed.length)
        return ahead.takeIf { a -> a.all { it.isLetter() || it == '\'' || it == '’' || it == '-' } }
    }

    /** The word ended [word]+[end] is now [fixed]+[end], the letters typed since ([ahead]) kept after it as they were. */
    private fun fixBehind(word: String, end: String, fixed: String, ahead: String) {
        val ic = currentInputConnection ?: return
        own = true
        justBefore = null
        ic.beginBatchEdit()
        ic.deleteSurroundingText(word.length + end.length + ahead.length, 0)
        ic.commitText(fixed + end + ahead, 1)
        ic.endBatchEdit()
        // The word typed was a slip: not counted towards learning it.
        if (speller?.isWord(word) != true) learned.slip(word)
    }

    /** Our own typing moved the cursor (not a tap, not ⌫): no look at the word around it. */
    private var own = false
    private var around: kotlinx.coroutines.Job? = null

    /**
     * The cursor was put in a word, or ⌫ took a letter of it: up to three
     * words for it, the whole word (its letters or accents, or its agreement
     * with the words before), written instead of it with a tap.
     */
    private fun lookAround() {
        val s = speller ?: return
        around?.cancel()
        around = scope.launch {
            // Moving the cursor or erasing fast: wait for a short pause (one question to the app, not one per step).
            delay(150)
            val ic = currentInputConnection ?: return@launch
            val before = ic.getTextBeforeCursor(48, 0)?.toString() ?: return@launch
            val after = ic.getTextAfterCursor(24, 0)?.toString() ?: ""
            val head = before.takeLastWhile { it.isLetter() || it == '-' }
            val tail = after.takeWhile { it.isLetter() || it == '-' }
            val word = (head + tail).trim('-')
            if (word.length < 2 || word != head + tail || !word.first().isLetter()) return@launch
            val rest = before.dropLast(head.length)
            val g = grammar
            val found = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                if (!s.isWord(word)) s.proposals(word, Learned.wordBefore(rest + word, word), learned, 3) { isActive }
                else (listOfNotNull(g?.fix(rest, word)) + s.otherAccents(word)).distinct().take(3)
            }
            if (found.isEmpty() || state.proposal != null) return@launch
            state.proposal = Proposal(head, found, null, tail, touched = true)
        }
    }

    /** The word just before the cursor (after « l' », « qu' »… if those make no word with it). */

    private fun lastWord(before: CharSequence): String? {
        val run = before.toString().takeLastWhile { it.isLetter() || it == '\'' || it == '’' || it == '-' }.trimStart('\'', '’', '-')
        if (run.isEmpty()) return null
        val s = speller
        val cut = run.lastIndexOfAny(charArrayOf('\'', '’'))
        val word = if (cut >= 0 && s != null && !s.isWord(run)) run.substring(cut + 1) else run
        return word.trimEnd('\'', '’', '-').takeIf { it.isNotEmpty() && it.first().isLetter() }
    }

    private val MAX_COPIES = 3

    private fun imm() = getSystemService(InputMethodManager::class.java)

    private fun clipboard() = getSystemService(android.content.ClipboardManager::class.java)

    /** A copy while the keyboard is open: the 📋 bar shows it at once. */
    private val clipListener = android.content.ClipboardManager.OnPrimaryClipChangedListener { takeCopy() }

    /** Something copied: its time (Android's), its text, whether it is a password. */
    private class Copied(val at: Long, val text: String, val sensitive: Boolean)

    /**
     * The last copies, newest first, 3 at most (a 4th pushes the oldest out).
     * Kept only in memory, never written anywhere.
     */
    private val copies = ArrayList<Copied>()

    /** The copies already pasted or taken off (their time): not offered again. */
    private val gone = HashSet<Long>()

    /** What Android holds now, put first on the 📋 bar if it is new. */
    private fun takeCopy() {
        val clip = runCatching { clipboard()?.primaryClip }.getOrNull()
        val at = clip?.description?.timestamp ?: 0L
        // Older than an hour: from before the keyboard was (re)started, not offered.
        if (clip != null && clip.itemCount > 0 && at !in gone && copies.none { it.at == at } && System.currentTimeMillis() - at < 60 * 60_000) {
            // Text only: a copy that points to a file is not read here (that would be I/O on the main thread).
            val item = clip.getItemAt(0)
            val text = (item.text?.toString() ?: if (item.uri == null) item.coerceToText(this)?.toString() else null).orEmpty()
            if (text.isNotBlank()) {
                val sensitive = clip.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true
                copies.removeAll { it.text == text } // the same text again: moved first
                copies.add(0, Copied(at, text, sensitive))
                while (copies.size > MAX_COPIES) gone += copies.removeAt(copies.lastIndex).at
            }
        }
        showCopies()
    }

    private fun forget(copy: Copied) {
        copies.remove(copy)
        gone += copy.at
        showCopies()
    }

    /** The 📋 bar: a password copied stays a minute only, and shows as dots. */
    private fun showCopies() {
        val now = System.currentTimeMillis()
        copies.filter { it.sensitive && now - it.at > 60_000 }.forEach { gone += it.at; copies.remove(it) }
        state.clips = copies.map { ClipItem(it.at, if (it.sensitive) "•••••" else it.text.take(200).trim().replace(SPACES, " ").take(40)) }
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
        // Once per process, holding only the file (never this service: a keyboard restarted is let go).
        if (!crashKept) {
            crashKept = true
            val file = java.io.File(applicationContext.filesDir, app.wuos.system.Device.KEYBOARD_CRASH)
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, error ->
                runCatching { file.writeText("${java.util.Date()}\n${android.util.Log.getStackTraceString(error).take(4000)}") }
                previous?.uncaughtException(thread, error)
            }
        }
        super.onCreate()
        savedState.performRestore(null)
        clipboard()?.addPrimaryClipChangedListener(clipListener)
        lifecycleRegistry.currentState = Lifecycle.State.RESUMED
    }

    override fun onDestroy() {
        clipboard()?.removePrimaryClipChangedListener(clipListener)
        if (learned.dirty) learned.save(learnedFile())
        touch.settle(); if (touch.dirty) touch.save(touchFile())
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

    /** The two files [readLook] last read, as they were then (when written, how long): unchanged, not read again. */
    private var lookStamp: List<Long>? = null
    /** WuOS's settings as [readLook] last read them. */
    private var prefs = Prefs()

    /**
     * WuOS's look (prefs.json) and the keyboard's own (keyboard.json), as
     * chosen in Personnaliser or with ☺ held down: read again only when one
     * of them changed, so a keyboard opening on each field reads no file.
     */
    private fun readLook() {
        val files = listOf(java.io.File(filesDir, "prefs.json"), java.io.File(filesDir, "keyboard.json"))
        val stamp = files.flatMap { listOf(it.lastModified(), it.length()) }
        if (stamp == lookStamp) return
        prefs = JsonStore(this, "prefs.json", Prefs.serializer()).load() ?: Prefs()
        // Its style and colours (in the theme's hues, or its own: see keyLook).
        val choice = KeyboardChoice.load(this)
        applyLook(prefs)
        state.style = choice.style
        state.particles = choice.particles
        state.vibration = choice.vibration
        state.colours = choice.colours
        state.own = choice.own
        // Taken after reading: a choice turned into today's (written back by load) is not read twice.
        lookStamp = files.flatMap { listOf(it.lastModified(), it.length()) }
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        readLook()
        readTouch()
        takeCopy()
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
        val password = variation in setOf(
            InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
        )
        kaoHere = prefs.keyboardKaomoji && cls == InputType.TYPE_CLASS_TEXT && !password
        if (kaoHere) readKaomoji()
        undo = null
        kept = null
        justBefore = null
        if (!oldFingerGone) {
            oldFingerGone = true
            val file = java.io.File(filesDir, "finger.txt")
            scope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { file.delete() } }
        }
        selecting = info.initialSelStart != info.initialSelEnd
        editor = info.packageName.orEmpty()
        forgetProposal()
        state.suggesting = correct
        if (correct) { readWords(); readLearned() }
        if (!restarting) {
            state.emojis = false
            state.shift = KeyboardState.Shift.OFF
        }
        state.page = if (numeric) Keys.Page.PAD else Keys.Page.LETTERS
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

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        // The settings never stay open for the next field.
        state.tuning = false
        state.holding = 0f
        saveLearned()
        saveTouch()
    }

    // The cursor moved (a tap in the text, or our own typing): a capital if a sentence starts there.
    override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int, candidatesStart: Int, candidatesEnd: Int) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        selecting = newSelStart != newSelEnd
        // The cursor moved by itself (a tap in the text, the app): ask again; after our own letter, still known.
        if (!(own && fresh)) justBefore = null
        fresh = false
        state.refreshCaps(typist)
        // The cursor went elsewhere (a tap in the text): the proposal goes.
        state.proposal?.let { p ->
            val typed = p.typed + (p.end ?: "")
            val now = justBefore?.takeIf { it.length >= typed.length }?.takeLast(typed.length) ?: currentInputConnection?.getTextBeforeCursor(typed.length, 0)?.toString()
            if (newSelStart != newSelEnd || now != typed) forgetProposal()
        }
        // A tap in a word, or ⌫ in it (not our own typing): the words it may be.
        val ours = own
        own = false
        if (!ours && !selecting && correct && state.layout == Prefs.KeyboardLayout.AZERTY && state.proposal == null) lookAround()
    }
}


private val SPACES = Regex("\\s+")

/** The keyboard's crash note is set up once per process (see onCreate). */
@Volatile private var crashKept = false
