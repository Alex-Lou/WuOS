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
    /**
     * « Corrections sûres » for this field (Réglages → Clavier, on by default; never in passwords, addresses, numbers):
     * only accents and apostrophes with one way, even with [correct] off ([InContext.atEnd] safe).
     */
    private var safe = false
    /** A no-break space before ? ! : ; typed right after a word ([FrenchSpaces]), for this field (never in passwords, addresses, numbers). */
    private var frenchSpaces = false
    /**
     * The last correction, put back by ⌫ typed just after: the word typed, what was written
     * instead ([written], just before the cursor), and what ⌫ puts back in its place ([restore]).
     */
    private class Undo(val word: String, val written: String, val restore: String)
    private var undo: Undo? = null
    /** The word put back by ⌫: not corrected again at the next space. */
    private var kept: String? = null

    private val typist = object : Typist {
        override fun type(text: String) {
            val started = System.nanoTime()
            try { typeNow(text) } finally {
                // The word ended: its touches were handed to its correction (propose), the next word starts afresh.
                if (text.firstOrNull()?.let { it in Corrector.ENDS } == true) trail.clear()
                slow("Une touche", started, 40)
            }
            if (kaoHere && state.proposal?.words.isNullOrEmpty()) lookKaomoji()
        }

        override fun aimed(dx: Float, dy: Float) { aimX = dx; aimY = dy; aimSet = true }

        override fun pickKaomoji(choice: String) {
            val offer = state.kaomoji ?: return
            state.kaomoji = null
            trail.clear()
            val ic = currentInputConnection ?: return
            // Only if the text is still as it was (the cursor not moved meanwhile).
            if (ic.getTextBeforeCursor(offer.typed.length, 0)?.toString() != offer.typed) return
            own = true
            justBefore = null
            undo = null
            val written = choice + if (offer.spaced(choice)) " " else ""
            ic.beginBatchEdit()
            ic.deleteSurroundingText(offer.typed.length, 0)
            ic.commitText(written, 1)
            ic.endBatchEdit()
            ownEdit(written.length - offer.typed.length)
            state.refreshCaps(this)
        }

        private fun typeNow(text: String) {
            forgetProposal(keepEnding = true) // the next letter: the proposal goes (the last word's correction still comes)
            val ic = currentInputConnection ?: return
            own = true
            val ends = text.firstOrNull()?.let { it in Corrector.ENDS } == true
            noteTouch(text, ends)
            // Each question to the app waits for it (slow when it is busy): the selection is known from onUpdateSelection.
            // The words read for the corrections: all of them (« Correction des mots »), or the sure ones only.
            val reading = (correct || safe) && state.layout == Prefs.KeyboardLayout.AZERTY && !selecting
            val spaces = frenchSpaces && state.layout == Prefs.KeyboardLayout.AZERTY && !selecting
            // The text before the cursor is kept for the corrections, and wherever a capital may start a sentence
            // (else the capitals asked the app again at each letter, and again when it told the cursor moved).
            // Never in a password, an address, a number: those are not read at all.
            val keep = !selecting && (reading || state.autoCap || spaces)
            // Known from our own last letter (nothing else moved the cursor since), else asked once.
            val read = if (keep) justBefore ?: ic.getTextBeforeCursor(KEPT, 0)?.toString() else null
            // A word ended: the language it and the ones before are in. Spanish or English: everything French below
            // (corrections, proposals, spaces, words learned) leaves the text alone.
            if (ends && read != null && (reading || spaces)) speaking = languages?.of(read) ?: Spoken.FRENCH
            val french = reading && speaking == Spoken.FRENCH
            val spacing = spaces && speaking == Spoken.FRENCH
            // Proposals and the words written for a slip: only with « Correction des mots » on.
            val proposing = french && correct
            // « ok :) », « http :/ »: the space put before « : » or « ; » goes, the face or the link going on.
            val face = if (spacing && !ends && read != null) FrenchSpaces.undone(read, text) else null
            if (face != null && read != null) {
                undo = null
                val mark = face.last()
                ic.beginBatchEdit()
                ic.deleteSurroundingText(2, 0)
                ic.commitText("$mark$text", 1)
                ic.endBatchEdit()
                ownEdit(text.length - 1)
                justBefore = rewritten(read, 2, "$mark$text")
                return
            }
            // « donne . » → « donne. »: French puts no space before . or ,, the space typed just before goes.
            if (spacing && ends && read != null && FrenchSpaces.dropsSpace(read, text)) {
                undo = null
                ic.beginBatchEdit()
                ic.deleteSurroundingText(1, 0)
                ic.commitText(text, 1)
                ic.endBatchEdit()
                ownEdit(text.length - 1)
                justBefore = rewritten(read, 1, text)
                return
            }
            // « quoi? » → « quoi ? »: French's no-break space before ? ! : ; typed right after a word.
            val end = if (spacing && ends && read != null && FrenchSpaces.before(read, text)) "${FrenchSpaces.SPACE}$text" else text
            val before: CharSequence = if (french) read ?: "" else ""
            // At a space or a mark: the hand list first (ça, j'ai…), then the accents with only one way.
            val word = if (french) lastWord(if (ends) before else "$before$text") else null
            // A word the person uses (learned): never corrected.
            val known = word != null && learned.knows(word)
            // ⇧ touched as the « q » just above it (« qlumo » → Lumo): only from where the finger landed (InContext.shiftForQ).
            val shifted = if (french && ends && !known && word != null && word.lowercase() != kept) {
                InContext.shiftForQ(word, trail.forWord(word), speller, learned)?.let { Corrector.Fix(word, it) }
            } else null
            // With the words around it: « t ecris » → t'écris, « des pates » → pâtes, « merci a » → à (InContext).
            val fix = shifted ?: if (french && ends && !known) InContext.atEnd(before, word, speller, learned, kept, grammar, safe = !correct) else null
            val prev = word?.let { Learned.wordBefore(if (ends) before else "$before$text", it) }
            val wasKept = kept
            if (ends) kept = null
            val done = fix
            if (done == null) {
                undo = null
                if (ends && word != null) learn(word, prev)
                ic.commitText(end, 1)
                ownEdit(end.length)
                // An app that did not answer (null): nothing is assumed, it is asked again next time.
                justBefore = read?.let { "$it$end".takeLast(KEPT) }
                if (!proposing) {
                    if (ends && word != null && unknown(word)) state.proposal = Proposal(word, emptyList(), end, keep = word)
                    return
                }
                // Words joined by a full stop (the key beside the space bar): spaces proposed.
                val run = if (french && ends) before.toString().takeLastWhile { it.isLetter() || it == '.' } else ""
                val spaced = if ('.' in run.trimStart('.')) speller?.spaces(run.trimStart('.')) else null
                if (spaced != null) { state.proposal = Proposal(run.trimStart('.'), listOf(spaced), end); return }
                // Not a word (and, while typed, no word starts so): a proposal, not written.
                // « on'mange »: the apostrophe (just above the space bar) touched for the space. Only « mange » is the
                // word read here (after « l' », « qu' »… that is right), so the whole run is looked at instead when it
                // reads as words glued that way (Speller.glued: never after a real elision, l'heure, qu'il).
                val glued = if (ends && word != null) apostropheGlued(before, word) else null
                if (glued != null && glued.lowercase() != wasKept) {
                    propose(glued, end, Learned.wordBefore(before, glued), before.dropLast(glued.length).toString())
                    return
                }
                // Just after « t' » (glued, no space): its search knows only a word starting with a vowel can come.
                val searchPrev = prev ?: if (ends && word != null) InContext.elidedBefore(before, word) else null
                if (word != null && word.lowercase() != wasKept) propose(word, if (ends) end else null, searchPrev, if (ends) before.dropLast(word.length).toString() else null)
                return
            }
            ic.beginBatchEdit()
            ic.deleteSurroundingText(done.word.length, 0)
            ic.commitText(done.replacement + end, 1)
            ic.endBatchEdit()
            ownEdit(done.replacement.length + end.length - done.word.length)
            justBefore = read?.let { rewritten(it, done.word.length, done.replacement + end) }
            undo = Undo(done.word, done.replacement + end, done.word + end)
            // Above the keys, the word as typed, first, in quotes: one tap puts it back (as ⌫ right after).
            state.proposal = Proposal(done.replacement, listOf(done.word), end, revert = true)
        }

        // A letter written as its finger came down, then changed: an accent chosen by holding it,
        // or the key the finger slid onto. Only if the text still ends with it (else nothing is touched).
        override fun retype(old: String, new: String): Boolean {
            val ic = currentInputConnection ?: return false
            // Known from our own typing (no question to the app) when nothing else moved the cursor.
            val now = justBefore ?: ic.getTextBeforeCursor(old.length, 0)
            val meant = Keys.retype(now, old, new) ?: return false
            // Another key (the finger slid to it): its touch was not on that key, the word goes without touches.
            // An accent of the same key keeps it.
            if (old.length != 1 || meant.length != 1 || TouchTrail.plainOf(old[0]) != TouchTrail.plainOf(meant[0])) trail.clear()
            forgetProposal(keepEnding = true)
            own = true
            undo = null
            ic.beginBatchEdit()
            ic.deleteSurroundingText(old.length, 0)
            ic.commitText(meant, 1)
            ic.endBatchEdit()
            ownEdit(meant.length - old.length)
            justBefore = justBefore?.let { rewritten(it, old.length, meant) }
            state.refreshCaps(this)
            return true
        }

        override fun accept(word: String) {
            val p = state.proposal ?: return
            // The word as typed, after a change made by itself: put back as ⌫ just after does.
            if (p.revert) { forgetProposal(); putBack(); state.refreshCaps(this); return }
            forgetProposal()
            trail.clear()
            val ic = currentInputConnection ?: return
            val end = p.end ?: ""
            val typed = p.typed + end
            val was = justBefore
            // Only if the text is still as it was (the cursor not moved meanwhile): known without asking when it is.
            val now = was?.takeIf { it.length >= typed.length }?.takeLast(typed.length) ?: ic.getTextBeforeCursor(typed.length, 0)?.toString()
            if (now != typed) return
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
            ic.beginBatchEdit()
            ic.deleteSurroundingText(typed.length, p.after.length)
            ic.commitText(word + after, 1)
            ic.endBatchEdit()
            ownEdit(word.length + after.length - typed.length)
            justBefore = was?.takeIf { it.endsWith(typed) }?.let { rewritten(it, typed.length, word + after) }
            // Chosen by a tap: ⌫ just after erases letters of it, the word typed does not come back.
            undo = null
            // The word typed was a slip (not when it was a word, put in agreement); the one chosen follows the word before.
            val whole = p.typed + p.after
            if (speller?.isWord(whole) != true) learned.slip(whole)
            val prev = (justBefore ?: ic.getTextBeforeCursor(40 + word.length + after.length, 0))?.dropLast(after.length)
                ?.let { Learned.wordBefore(it, word.substringBefore(' ')) }
            if (prev != null && word.none { it == ' ' || it == '.' }) learned.pair(prev, word)
            state.refreshCaps(this)
        }

        override fun keep(word: String) {
            learned.choose(word)
            saveLearned()
            state.proposal = Proposal(word, emptyList(), null, keep = word, kept = true)
        }

        override fun stop() {
            trail.clear()
            own = true
            justBefore = null
            undo = null
            forgetProposal()
            val ic = currentInputConnection ?: return
            ic.beginBatchEdit()
            ic.deleteSurroundingText(1, 0)
            ic.commitText(". ", 1)
            ic.endBatchEdit()
            ownEdit(1)
        }

        override fun paste(id: Long) {
            val copy = copies.firstOrNull { it.at == id } ?: return
            trail.clear()
            own = true
            justBefore = null
            undo = null
            forgetProposal()
            currentInputConnection?.commitText(copy.text, 1)
            ownEdit(copy.text.length)
            forget(copy)
            state.refreshCaps(this)
        }

        override fun dismissClip(id: Long) {
            copies.firstOrNull { it.at == id }?.let { forget(it) }
        }

        /**
         * Just after a correction: the word as it was typed comes back instead (and is not corrected again at the next
         * space). False when there is none, or the text is no longer as it left it.
         */
        private fun putBack(): Boolean {
            val was = justBefore
            val u = undo
            undo = null
            val ic = currentInputConnection
            val now = if (u == null) null else was?.takeIf { it.length >= u.written.length }?.takeLast(u.written.length) ?: ic?.getTextBeforeCursor(u.written.length, 0)?.toString()
            if (u == null || ic == null || now != u.written) return false
            trail.clear()
            ic.beginBatchEdit()
            ic.deleteSurroundingText(u.written.length, 0)
            ic.commitText(u.restore, 1)
            ic.endBatchEdit()
            ownEdit(u.restore.length - u.written.length)
            // Still known without asking the app: the text kept, the word put back in it.
            justBefore = was?.takeIf { it.endsWith(u.written) }?.let { rewritten(it, u.written.length, u.restore) }
            kept = u.word.lowercase()
            // Not learned by itself: « + word » offered (even a word of the dictionary: « lance », never made « lancé » again).
            if (choosing) {
                if ((correct || safe) && Learned.choosable(u.word) && !learned.knows(u.word)) state.proposal = Proposal(u.word, emptyList(), null, keep = u.word)
            } else if (correct || safe) learned.kept(u.word)
            own = true
            return true
        }

        // A key event, not "delete one char": the app removes a whole emoji, or the selection.
        // Just after a correction: the word as it was typed comes back instead.
        override fun delete() {
            forgetProposal()
            if (putBack()) return
            val was = justBefore
            justBefore = null
            // A key event: the app removes a whole emoji, or the selection (by how much is not known here).
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
            // A plain letter, sign or space before the cursor: the app takes exactly that one, so the text stays
            // known (no question to the app at the next key, nor for the capitals now). Anything else (an emoji,
            // a selection, nothing known): by an amount not known here, asked again when needed.
            val one = was?.takeIf { !selecting && Keys.erasesOne(it) }
            if (one != null) { ownEdit(-1); justBefore = rewritten(one, 1, ""); trail.pop() }
            else { ownEdit(null); trail.clear() }
        }

        // The app's own action (Envoyer, Rechercher…) when it has one, else a new line.
        override fun enter() { trail.clear(); fixAtEnter(); own = true; justBefore = null; undo = null; forgetProposal(); sendKeyChar('\n'); ownEdit(null) }

        /**
         * ↵ ends the last word too (a message sent with « à tout a l heure »): what a space would have put right
         * (the hand list, a lone letter's apostrophe, the accents, « a » or « à ») is put before it goes. Not the
         * slower search for a slip, and no ⌫ to put it back (the message may be gone already).
         */
        private fun fixAtEnter() {
            if (!(correct || safe) || state.layout != Prefs.KeyboardLayout.AZERTY || selecting) return
            val ic = currentInputConnection ?: return
            val before = justBefore ?: ic.getTextBeforeCursor(KEPT, 0)?.toString() ?: return
            if ((languages?.of(before) ?: Spoken.FRENCH) != Spoken.FRENCH) return
            val word = lastWord(before) ?: return
            if (learned.knows(word)) return
            val fix = InContext.atEnd(before, word, speller, learned, kept, grammar, safe = !correct) ?: return
            if (!before.endsWith(fix.word)) return
            own = true
            ic.beginBatchEdit()
            ic.deleteSurroundingText(fix.word.length, 0)
            ic.commitText(fix.replacement, 1)
            ic.endBatchEdit()
            ownEdit(fix.replacement.length - fix.word.length)
        }

        override fun moveCursor(steps: Int) {
            trail.clear()
            own = false
            justBefore = null
            undo = null
            forgetProposal()
            val key = if (steps < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
            repeat(Math.abs(steps)) { sendDownUpKeyEvents(key) }
            ownEdit(null)
        }

        // Just after typing, the text is already known (no question to the app); else asked.
        override fun before(): CharSequence = justBefore?.takeLast(4)
            ?: currentInputConnection?.getTextBeforeCursor(KEPT, 0)?.toString()?.also { if (!selecting) justBefore = it }?.takeLast(4) ?: ""

        // The word being typed (French AZERTY with the corrector on, as for the corrections): "" otherwise.
        override fun wordSoFar(): String {
            if (!(correct && speaking == Spoken.FRENCH && state.layout == Prefs.KeyboardLayout.AZERTY && !selecting)) return ""
            // Asked at each key down otherwise (the letter waits for the app's answer): kept once asked.
            val before = justBefore ?: currentInputConnection?.getTextBeforeCursor(KEPT, 0)?.toString()?.also { justBefore = it } ?: return ""
            return lastWord(before) ?: ""
        }

        // The person's own words first (their names: never pushed away), then the dictionary.
        // Where this person really touches the letters (learned here, kept on the phone).
        override val touchModel: TouchModel get() = touch

        override fun likely(start: String): Int? {
            val s = speller ?: return null
            // The apostrophe after « m », « l », « qu »…: as likely as the commonest word (« m'… » is never pulled to « mn… »).
            if (start.endsWith("'")) return s.goesOn(start).takeIf { it >= 0 } ?: s.prefixWeight(start)
            val dictionary = s.prefixWeight(start)
            // The person's own words count as common ones (as in Speller's proposals), not as the commonest:
            // a slip learned by mistake no longer pulls every touch near it towards itself.
            return if (learned.starts(start)) maxOf(dictionary, LEARNED_WEIGHT) else dictionary
        }

        // For the space bar touched a little high (Keys.spaceRather): a word of hers is a finished word, and goes on
        // as her words do, as common ones (as in likely).
        override fun wordWeight(word: String): Int? {
            val s = speller ?: return null
            val f = s.complete(word)
            return if (learned.knows(word)) maxOf(f, LEARNED_WEIGHT) else f
        }

        override fun goesOn(start: String): Int? {
            val s = speller ?: return null
            val dictionary = s.goesOn(start)
            return if (learned.starts(start)) maxOf(dictionary, LEARNED_WEIGHT) else dictionary
        }

        override fun newLine() { trail.clear(); own = true; justBefore = null; undo = null; forgetProposal(); currentInputConnection?.commitText("\n", 1); ownEdit(1) }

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
    /** Tells the language written (read with the words), and the one the last words were in: French until told otherwise. */
    @Volatile private var languages: Languages? = null
    private var speaking = Spoken.FRENCH
    private var proposing: kotlinx.coroutines.Job? = null

    /** Text is selected in the field (told by onUpdateSelection: not asked at each letter). */
    private var selecting = false
    /**
     * Where the finger landed for each letter of the word being typed (TouchTrail), for its correction at
     * its end. Main thread only; the search gets a copy. Forgotten whenever the text moves in a way the
     * keyboard did not type letter by letter (the cursor moved, a paste, a word chosen…).
     */
    private val trail = TouchTrail()
    /** The touch told by [Typist.aimed] for the letter about to be typed ([aimSet]: one is waiting). */
    private var aimX = 0f
    private var aimY = 0f
    private var aimSet = false

    /**
     * [text] is being typed: a letter with its touch joins the word's touches; a letter without one (or over a
     * selection) leaves the word without them; any other sign that does not end the word too. The word's end
     * forgets them after its correction is looked for (in [Typist.type]).
     */
    private fun noteTouch(text: String, ends: Boolean) {
        val had = aimSet
        aimSet = false
        val c = text.singleOrNull()
        when {
            ends -> {}
            c != null && (c.isLetter() || c == '\'' || c == '’') && had && !selecting -> trail.add(c, aimX, aimY)
            else -> trail.clear()
        }
    }
    /**
     * The text before the cursor (its last 48 letters) as our own typing left
     * it: kept while nothing else moves the cursor, so a letter does not ask
     * the app again and again (each question waits for the app).
     */
    private var justBefore: String? = null
    /** Where our own edits leave the cursor: Android's word that it moved is ours (keep [justBefore]) or not (forget it). */
    private val edits = OwnEdits()
    /** Our own edit moved the cursor by [delta] characters (null: by an amount not known here, or over a selection). */
    private fun ownEdit(delta: Int?) = edits.edited(if (selecting) null else delta)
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
            // Before the French words: no correction is made without knowing the language.
            languages = runCatching { assets.open(Languages.FILE).bufferedReader().use { Languages.read(it) } }.getOrNull()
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
        // Where the finger landed for each of its letters (a copy: the next letters change the trail), when known.
        val taps = trail.forWord(word)
        // A word ended: its search goes on while the next one is typed (typing fast, it was lost), one at a time.
        if (end != null) ending?.cancel()
        val job = scope.launch {
            // Typing fast inside a word: wait for a short pause (each letter would start it all again).
            if (end == null) delay(50)
            val started = System.nanoTime()
            var sure: String? = null
            var margin = 0.0
            val found = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                val agreed = if (g != null && before != null) g.fix(before, word) else null
                // The word ended with a plain slip (« jje » → je): written at once, as on an iPhone.
                // One search for both (the sure word, else the proposals); stopped as soon as the next letter comes.
                if (end != null && agreed == null && !s.isWord(word)) {
                    val guess = s.guessed(word, prev, learned, 3, taps) { isActive }
                    sure = guess.sure
                    margin = guess.margin
                    if (guess.sure != null) emptyList() else (listOfNotNull(agreed) + guess.proposals).distinct().take(3)
                } else (listOfNotNull(agreed) + s.proposals(word, prev, learned, 3, taps) { isActive }).distinct().take(3)
            }
            slow("Correction cherchée (mot de ${word.length} lettres)", started, 250)
            // Left as typed (no sure correction), not a dictionary word: counted towards learning it. Not when its
            // letters are a word with accents (« pates »: pâtes, pâtés): that is a word typed without them, not one of
            // hers, and once learned it would never get its accents again (« des pates » → pâtes, InContext).
            // In WuOS, only the words chosen (« + word », below).
            if (!choosing && end != null && sure == null && !s.isWord(word) && !learned.knows(word) && s.otherAccents(word).isEmpty()) learned.typed(word)
            // Letters of the next word typed meanwhile (only those: no other space, no cursor moved).
            val ahead = if (end != null) typedSince(word + end) ?: return@launch else ""
            sure?.let { fixed ->
                // Never a real word or one of hers; and once she is two letters into the next word,
                // only a near-certain fix (accents, one key beside on a longer word): else left as typed.
                if (!s.mayFixBehind(word, fixed, ahead.length, margin, learned, prev)) return@launch
                // « t zcris » → t'écris: the lone letter before it, meant with its apostrophe, joined in the same change.
                val (typedRun, writtenRun) = InContext.withElision(before, word, fixed)
                if (ahead.isNotEmpty()) { fixBehind(typedRun, end!!, writtenRun, ahead); return@launch }
                state.proposal = Proposal(typedRun, listOf(writtenRun), end)
                typist.accept(writtenRun)
                // ⌫ just after: what was typed comes back (and stays); the word alone is the one kept.
                val written = writtenRun + if (end!!.last().isWhitespace()) end else "$end "
                undo = Undo(word, written, typedRun + end)
                // Above the keys, the word as typed, first, in quotes: one tap puts it back (as ⌫ right after).
                state.proposal = Proposal(writtenRun, listOf(typedRun), written.substring(writtenRun.length), revert = true)
                return@launch
            }
            val keep = word.takeIf { end != null && unknown(it) }
            if ((found.isEmpty() && keep == null) || ahead.isNotEmpty()) return@launch
            state.proposal = Proposal(word, if (keep != null) found.take(2) else found, end, keep = keep)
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
        // Known without asking the app when our own typing left it so (and the word is wholly in it).
        val kept = justBefore?.takeIf { val at = it.lastIndexOf(typed); at > 0 || (at == 0 && it.length < KEPT) }
        val before = kept ?: currentInputConnection?.getTextBeforeCursor(typed.length + 32, 0)?.toString() ?: return null
        val i = before.lastIndexOf(typed)
        if (i < 0 || (i > 0 && before[i - 1].isLetter())) return null
        val ahead = before.substring(i + typed.length)
        return ahead.takeIf { a -> a.all { it.isLetter() || it == '\'' || it == '’' || it == '-' } }
    }

    /** The word ended [word]+[end] is now [fixed]+[end], the letters typed since ([ahead]) kept after it as they were. */
    private fun fixBehind(word: String, end: String, fixed: String, ahead: String) {
        val ic = currentInputConnection ?: return
        own = true
        val was = justBefore
        val typed = word + end + ahead
        val written = fixed + end + ahead
        ic.beginBatchEdit()
        ic.deleteSurroundingText(typed.length, 0)
        ic.commitText(written, 1)
        ic.endBatchEdit()
        ownEdit(written.length - typed.length)
        justBefore = was?.takeIf { it.endsWith(typed) }?.let { rewritten(it, typed.length, written) }
        // No « ⌫ puts it back » here: letters of the next word are already typed, and ⌫ now is meant for them
        // (it would bring the slip back, and half learn it). The word is fixed only when nearly certain (mayFixBehind).
        undo = null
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
            // French words for a French text only.
            if ((languages?.of(before + tail) ?: Spoken.FRENCH) != Spoken.FRENCH) return@launch
            val rest = before.dropLast(head.length)
            val g = grammar
            val found = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                if (!s.isWord(word)) s.proposals(word, Learned.wordBefore(rest + word, word), learned, 3) { isActive }
                else (listOfNotNull(g?.fix(rest, word)) + s.otherAccents(word)).distinct().take(3)
            }
            val keep = word.takeIf { unknown(it) }
            if ((found.isEmpty() && keep == null) || state.proposal != null) return@launch
            state.proposal = Proposal(head, if (keep != null) found.take(2) else found, null, tail, touched = true, keep = keep)
        }
    }

    /** WuOS keeps only the words chosen; WuPad, the keyboard on its own, still learns them as they are typed. */
    private val choosing by lazy { packageName == "app.wuos" }

    /** [word] is in no list, French or hers: « + word » may be offered. */
    private fun unknown(word: String): Boolean {
        val s = speller ?: return false
        return choosing && Learned.choosable(word) && !s.isWord(word) && !learned.knows(word)
    }

    /** See [InContext.apostropheGlued]. */
    private fun apostropheGlued(before: CharSequence, word: String): String? = InContext.apostropheGlued(before, word, speller, learned)

    /** The word just before the cursor (after « l' », « qu' »… if those make no word with it). */

    private fun lastWord(before: CharSequence): String? = InContext.lastWord(before, speller)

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
        stopListening = runCatching {
            KeyboardAway.listen(this) { askedAt -> if (isInputViewShown && KeyboardAway.goes(openedAt, askedAt)) requestHideSelf(0) }
        }.getOrNull()
        lifecycleRegistry.currentState = Lifecycle.State.RESUMED
    }

    /** See [KeyboardAway]. */
    private var stopListening: (() -> Unit)? = null
    /** When it was last shown for a field. */
    private var openedAt = 0L

    override fun onDestroy() {
        stopListening?.invoke()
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
        // son_clavier.json too: « Son clavier » switched in WuOS's Personnaliser (another process) is caught here.
        val files = listOf(java.io.File(filesDir, "prefs.json"), java.io.File(filesDir, "keyboard.json"), java.io.File(filesDir, "son_clavier.json"))
        val stamp = files.flatMap { listOf(it.lastModified(), it.length()) }
        if (stamp == lookStamp) return
        prefs = JsonStore(this, "prefs.json", Prefs.serializer()).load() ?: Prefs()
        // Its style and colours (in the theme's hues, or its own: see keyLook).
        val choice = KeyboardChoice.load(this)
        applyLook(prefs)
        state.keyScale = prefs.keyboardKeySize.scale
        state.style = choice.style
        state.particles = choice.particles
        state.vibration = choice.vibration
        state.colours = choice.colours
        state.own = choice.own
        // « Son clavier » on or off: the effects act as her modest phone's, or this phone's again.
        runCatching { EffectBudget.of(this).setModest(HerKeyboard.load(this).on) }
        // Taken after reading: a choice turned into today's (written back by load) is not read twice.
        lookStamp = files.flatMap { listOf(it.lastModified(), it.length()) }
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        openedAt = android.os.SystemClock.uptimeMillis()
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
        safe = prefs.keyboardSafe && cls == InputType.TYPE_CLASS_TEXT && !noCaps && !noSuggestions
        // French spaces: text only, never in a link, an address, a password (those are noCaps), nor a number.
        frenchSpaces = prefs.keyboardFrenchSpaces && cls == InputType.TYPE_CLASS_TEXT && !noCaps
        val password = variation in setOf(
            InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
        )
        kaoHere = prefs.keyboardKaomoji && cls == InputType.TYPE_CLASS_TEXT && !password
        if (kaoHere) readKaomoji()
        undo = null
        kept = null
        justBefore = null
        trail.clear()
        aimSet = false
        edits.reset(info.initialSelStart, info.initialSelEnd)
        if (!oldFingerGone) {
            oldFingerGone = true
            val file = java.io.File(filesDir, "finger.txt")
            scope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { file.delete() } }
        }
        selecting = info.initialSelStart != info.initialSelEnd
        editor = info.packageName.orEmpty()
        forgetProposal()
        state.suggesting = correct
        speaking = Spoken.FRENCH // another field: told again by its first word
        if (correct || safe) { readWords(); readLearned() }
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
        // Where one of our own edits put the cursor (typing fast, several are told late, one after the other):
        // the text kept is still right. Anywhere else (a tap in the text, the app): asked again when needed.
        val mine = edits.moved(newSelStart, newSelEnd)
        if (!mine) { justBefore = null; trail.clear() }
        state.refreshCaps(typist)
        // The cursor went elsewhere (a tap in the text): the proposal goes.
        state.proposal?.let { p ->
            val typed = p.typed + (p.end ?: "")
            val now = justBefore?.takeIf { it.length >= typed.length }?.takeLast(typed.length) ?: currentInputConnection?.getTextBeforeCursor(typed.length, 0)?.toString()
            if (newSelStart != newSelEnd || now != typed) forgetProposal()
        }
        // A tap in a word, or ⌫ in it (not our own typing): the words it may be.
        // Our own letters told late no longer count as a tap (it opened proposals while typing fast).
        val ours = own || mine
        own = false
        if (!ours && !selecting && correct && state.layout == Prefs.KeyboardLayout.AZERTY && state.proposal == null) lookAround()
    }
}


private val SPACES = Regex("\\s+")

/** How much of the text before the cursor is kept (as our own typing left it), and asked for when not known. */
private const val KEPT = 48

/**
 * The text kept before the cursor ([kept]) with its last [drop] characters replaced by [add].
 * Kept shorter than [KEPT] means « that is all the text there is » (the start of the field):
 * when a full one would shrink below that, it is no longer known (null: asked again once).
 */
internal fun rewritten(kept: String, drop: Int, add: String): String? {
    if (drop > kept.length) return null
    val r = kept.dropLast(drop) + add
    return if (kept.length >= KEPT && r.length < KEPT) null else r.takeLast(KEPT)
}

/** How much a word of the person's own (learned) makes its next letter likely: as a common word ([Keys.aim]). */
private const val LEARNED_WEIGHT = 14

/**
 * Which cursor moves told by Android are the keyboard's own typing. Each of our edits says
 * where it leaves the cursor; Android tells each move later, sometimes several at once or
 * only the last of a few. A move to one of the places expected is ours (the text kept before
 * the cursor is still right); anywhere else is someone else's (a tap in the text, the app).
 * Before, a flag meant « the next move is ours »: typing fast, the second letter's move came
 * after the flag was spent, so the text was asked again at the next key (the letter waiting
 * for the app) and a « tap in a word » was imagined. Without Android: tested (FastTypingTest).
 */
internal class OwnEdits {
    /** The cursor as Android last told it (-1: unknown, or text selected). */
    var cursor = -1
        private set
    private val waiting = ArrayDeque<Int>()

    /** One of our edits moved the cursor by [delta] characters; null: by an amount not known (a key event, a selection replaced). */
    fun edited(delta: Int?) {
        val base = waiting.lastOrNull() ?: cursor
        if (delta == null || base < 0) { waiting.clear(); cursor = -1; return }
        waiting.addLast(base + delta)
        // A field that never tells (some do not): the list never grows without end.
        while (waiting.size > 64) waiting.removeFirst()
    }

    /** Android tells the selection is now [start]–[end]: true when one of our own edits put the cursor there. */
    fun moved(start: Int, end: Int): Boolean {
        val i = if (start == end && start >= 0) waiting.indexOf(start) else -1
        if (i >= 0) repeat(i + 1) { waiting.removeFirst() } else waiting.clear()
        cursor = if (start == end && start >= 0) start else -1
        return i >= 0
    }

    /** A new field (or the same one again), its cursor as Android gives it. */
    fun reset(start: Int, end: Int) {
        waiting.clear()
        cursor = if (start == end && start >= 0) start else -1
    }
}

/** The keyboard's crash note is set up once per process (see onCreate). */
@Volatile private var crashKept = false
