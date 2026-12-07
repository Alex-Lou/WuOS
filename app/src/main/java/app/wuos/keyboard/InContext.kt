package app.wuos.keyboard

/**
 * What is put right at a word's end (a space, a mark, or ↵), looking at the words around it. Without
 * Android: tested on its own (InContextTest), the keyboard ([WuKeyboard]) only writes what it says.
 *  - the hand list and a lone letter before a vowel ([Corrector]: « j ai » → j'ai), the second only when
 *    what it makes is French, the accents of the word after put back (« t ecris » → t'écris);
 *  - the accents that have only one way ([Speller.accents]: « deja » → déjà);
 *  - the accents chosen by the word before when the letters take several ([Speller.accentsAfter]:
 *    « des pates » → pâtes, not pâtés);
 *  - « a » or « à », from a short list of sure cases only (merci à, « Merci, à », c'est à, tout à l'heure,
 *    « toute a l'heure » → tout à l'heure, À demain); « il a », « on a », « y a », « n'a » and anything not in
 *    the list are left as typed;
 *  - « y » glued to the next word by a missed space, only after « n' », « j' »… or a subject (« n'yen » → n'y en).
 * All of it as one change, so that one ⌫ puts back what was typed.
 */
object InContext {

    /**
     * The change to make at the end of [word] (the last word of [before], the text before the cursor,
     * as [lastWord] reads it), or null. [kept]: the word put back with ⌫ just before (not changed again).
     * Without a dictionary ([speller] null): the hand list alone, as before.
     */
    fun atEnd(before: CharSequence, word: String?, speller: Speller?, learned: Learned?, kept: String?): Corrector.Fix? {
        val text = before.toString()
        var fix = Corrector.fixLast(text, kept)
        // « t en » → t'en: only when the word after the apostrophe is French (« j azerty » stays as typed).
        if (fix != null && ' ' in fix.word && speller != null) fix = elisionChecked(fix, speller, learned)
        // « n'yen » → n'y en: the space after « y » missed. Checked before the accents: « yen » is a word (the
        // currency) and would be left as it is, but never after « n' » or « il ».
        if (fix == null && word != null && word.lowercase() != kept) fix = yGlued(text, word)
        if (fix == null && word != null && word.lowercase() != kept && speller != null) {
            fix = speller.accents(word)?.let { Corrector.Fix(word, it) }
                ?: Learned.wordBefore(text, word)?.let { prev -> speller.accentsAfter(word, prev, learned) }?.let { Corrector.Fix(word, it) }
        }
        val now = fix?.let { text.dropLast(it.word.length) + it.replacement } ?: text
        val withA = accentOnA(now, text.length) ?: return fix
        // One change from the start of the first word touched: the « a » before, or the word just ended.
        var start = 0
        while (start < text.length && start < withA.length && text[start] == withA[start]) start++
        while (start > 0 && isWordChar(text[start - 1])) start--
        val typed = text.substring(start)
        if (typed.lowercase() == kept) return fix
        return Corrector.Fix(typed, withA.substring(start))
    }

    /** [fix] joins a lone letter to the next word: kept when that word is French (its accents put back), else null. */
    private fun elisionChecked(fix: Corrector.Fix, speller: Speller, learned: Learned?): Corrector.Fix? {
        val cut = fix.replacement.indexOf('\'')
        if (cut < 0) return fix
        val head = fix.replacement.substring(0, cut + 1)
        val next = fix.replacement.substring(cut + 1)
        val fixed = when {
            speller.isWord(next) || learned?.knows(next) == true -> next
            else -> speller.accents(next) ?: return null
        }
        return Corrector.Fix(fix.word, head + fixed)
    }

    /**
     * What may follow « y » when its space was missed (« n'yen » → n'y en, « il ya » → il y a), as typed
     * (without accents) → as written. Only the few that make « y » + word in everyday French.
     */
    private val AFTER_Y = mapOf(
        "en" to "en", "a" to "a", "ai" to "ai", "as" to "as", "avait" to "avait", "aura" to "aura", "aurait" to "aurait",
        "est" to "est", "etait" to "était", "vais" to "vais", "va" to "va", "vas" to "vas", "vont" to "vont",
        "allons" to "allons", "allez" to "allez", "suis" to "suis", "sont" to "sont",
    )

    /** The letters « y » follows with its apostrophe (n'y, j'y, m'y, t'y, s'y, l'y). */
    private val BEFORE_Y_ELIDED = setOf("n", "j", "m", "t", "s", "l")

    /** The subjects « y » follows with a space (« il y a », « on y va »): after them « ya », « yen » are never meant. */
    private val BEFORE_Y_SUBJECT = setOf("il", "elle", "on", "ils", "elles", "tu", "nous", "vous")

    /**
     * [word] (the word just ended, at the end of [text]) is « y » glued to the next word by a missed space,
     * when it can only be that: just after « n' », « j' »… (« n'yen » is nothing else), or a subject
     * (« il ya »). Never anywhere else: « le yen », « du yen » (the currency) stay. The fix, or null.
     */
    private fun yGlued(text: String, word: String): Corrector.Fix? {
        if (word.length < 2 || (word[0] != 'y' && word[0] != 'Y')) return null
        val rest = AFTER_Y[norm(word.substring(1))] ?: return null
        if (!text.endsWith(word)) return null
        val head = text.dropLast(word.length)
        val elided = head.endsWith("'") || head.endsWith("’")
        if (elided) {
            val letter = head.dropLast(1).takeLastWhile { it.isLetter() }
            if (norm(letter) !in BEFORE_Y_ELIDED) return null
        } else {
            val prev = Learned.wordBefore(text, word)?.let(::norm) ?: return null
            if (prev !in BEFORE_Y_SUBJECT) return null
        }
        val written = if (word.substring(1).all { !it.isLetter() || it.isUpperCase() } && word.length > 2) rest.uppercase() else rest
        return Corrector.Fix(word, word[0] + " " + written)
    }

    /** After these, « a » is always « à » (« merci à », « c'est à », « je vais à »): « a » the verb never follows them. */
    private val BEFORE_GRAVE = setOf("merci", "c'est", "est", "suis", "es", "sont", "vais", "vas", "va")

    /** « tout a » is « tout à » only before these (« tout à l'heure », « tout à coup », « tout à fait »): « tout a changé ». */
    private val AFTER_TOUT = setOf("l'heure", "coup", "fait")

    /**
     * « a » opening a sentence is « à » before these (« À demain », « à plus », « à tout à l'heure », « à toi »,
     * « À toute ! » said for « à tout à l'heure »): the verb « a » has its subject before it. Not after a comma
     * (« Paul, lui, a plus de temps »).
     */
    private val OPENING_GRAVE = setOf(
        "demain", "bientôt", "plus", "tout", "toute", "toi", "moi", "ce", "la", "l'heure",
        "lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi", "dimanche",
    )

    /** What ends a sentence, or opens one, just before its first word. */
    private const val SENTENCE = ".!?…(«\"“"

    /**
     * [text] with its « a » (the word just ended, or the one before it) made « à », or null when that is not
     * sure. [whole]: how long the text read is (when it is the most the keyboard keeps, the field may start
     * further back: nothing before the « a » then is not taken for the start of the text).
     */
    private fun accentOnA(text: String, whole: Int): String? {
        val last = token(text)
        if (last.isEmpty() || !last.last().isLetter()) return null
        val lower = norm(last)
        // « jusqu'a » (or « jusqu a », joined just before): always « jusqu'à ».
        if (lower == "jusqu'a") return text.dropLast(1) + grave(last.last())
        if (lower == "a") {
            // « Merci, a »: the comma hides the word before ([Learned.wordBefore] stops there), but after
            // « merci » the verb never comes, comma or not (« Merci, à tout à l'heure »). Only « merci ».
            val prev = Learned.wordBefore(text, last)?.let(::norm) ?: if (afterMerciComma(text.dropLast(last.length))) "merci" else return null
            return if (prev in BEFORE_GRAVE) text.dropLast(1) + grave(last.last()) else null
        }
        // The word before the one just ended: « a » between two words, decided by both.
        val rest = text.dropLast(last.length)
        if (!rest.endsWith(" ")) return null
        val head = rest.dropLast(1)
        val a = token(head)
        val prev = Learned.wordBefore(head, a)?.let(::norm)
        // « toute a l'heure » (« à toute ! » said, « à tout à l'heure » meant): the set phrase, « toute » made
        // « tout ». Only before « l'heure »: « toute la journée », « il a toute sa tête » are left alone.
        if (prev == "toute" && lower == "l'heure" && norm(a) in setOf("a", "à")) {
            val upToA = head.dropLast(a.length)
            val words = upToA.trimEnd()
            return words.dropLast(1) + upToA.substring(words.length) + grave(a.single()) + " " + last
        }
        if (norm(a) != "a") return null
        val sure = when (prev) {
            "tout" -> lower in AFTER_TOUT
            null -> lower in OPENING_GRAVE && opensSentence(head.dropLast(a.length), whole)
            else -> false
        }
        return if (sure) head.dropLast(1) + grave(a.single()) + " " + last else null
    }

    /** [head] (what comes before « a ») ends with « merci, » (spaces after the comma). */
    private fun afterMerciComma(head: String): Boolean {
        if (head.isEmpty() || !head.last().isWhitespace()) return false
        val t = head.trimEnd()
        if (!t.endsWith(",")) return false
        return norm(t.dropLast(1).trimEnd().takeLastWhile { it.isLetter() }) == "merci"
    }

    /** [before] (what comes before a word) means that word starts a sentence: the text's start, a new line, or after . ! ? */
    private fun opensSentence(before: String, whole: Int): Boolean {
        val trimmed = before.trimEnd()
        if (trimmed.isEmpty()) return whole < FIELD_KEPT
        if ('\n' in before.substring(trimmed.length)) return true
        return trimmed.last() in SENTENCE
    }

    /** As much text before the cursor as the keyboard keeps ([WuKeyboard]): read this long, the field may start earlier. */
    private const val FIELD_KEPT = 48

    private fun grave(a: Char) = if (a.isUpperCase()) 'À' else 'à'

    /** The letters and apostrophes at the end of [s] (« l'heure », « jusqu'a »). */
    private fun token(s: String) = s.takeLastWhile(::isWordChar).trimStart('\'', '’')

    private fun isWordChar(c: Char) = c.isLetter() || c == '\'' || c == '’'

    private fun norm(s: String) = s.lowercase().replace('’', '\'')

    /** The word just before the cursor (after « l' », « qu' »… if those make no word with it). */
    fun lastWord(before: CharSequence, speller: Speller?): String? {
        val run = before.toString().takeLastWhile { it.isLetter() || it == '\'' || it == '’' || it == '-' }.trimStart('\'', '’', '-')
        if (run.isEmpty()) return null
        val cut = run.lastIndexOfAny(charArrayOf('\'', '’'))
        val word = if (cut >= 0 && speller != null && !speller.isWord(run)) run.substring(cut + 1) else run
        return word.trimEnd('\'', '’', '-').takeIf { it.isNotEmpty() && it.first().isLetter() }
    }

    /** The letters that lose their vowel, as [Corrector] joins them (and « jusqu », « lorsqu », « puisqu »). */
    private val LONE = setOf("c", "d", "j", "l", "m", "n", "s", "t", "qu", "jusqu", "lorsqu", "puisqu")

    /**
     * Just before [word] in [text], such a letter and its apostrophe (« Je t'zcris » → "t'"), or null: what
     * comes before [word] for its search ([Speller.guessed]), only a word starting with a vowel being meant there.
     */
    fun elidedBefore(text: CharSequence, word: String): String? {
        val s = text.toString()
        if (!s.endsWith(word)) return null
        val head = s.dropLast(word.length)
        if (head.isEmpty() || (head.last() != '\'' && head.last() != '’')) return null
        val letter = head.dropLast(1).takeLastWhile { it.isLetter() }
        if (letter.lowercase() !in LONE) return null
        val previous = head.getOrNull(head.length - 2 - letter.length)
        if (previous != null && previous.isLetter()) return null
        return "$letter'"
    }

    /**
     * [before] (the text before a word) ends with such a letter alone and a space, meant as its apostrophe
     * (« Je t » then « zcris »): that letter, else null. Its word, once found ([Speller.guessed]), is joined to it.
     */
    fun loneElision(before: CharSequence): String? {
        if (!before.endsWith(" ")) return null
        val head = before.dropLast(1)
        val letter = head.takeLastWhile { it.isLetter() }.toString()
        if (letter.lowercase() !in LONE) return null
        val previous = head.getOrNull(head.length - 1 - letter.length)
        if (previous != null && !previous.isWhitespace() && previous !in "'’(«\"“[") return null
        if (head.dropLast(letter.length).trimEnd().lastOrNull()?.isDigit() == true) return null
        return letter
    }

    /**
     * The word [typed] just after [before] is surely [fixed] (found by [Speller.guessed]): what to rewrite.
     * When it starts with a vowel after a lone letter meant with its apostrophe, both (« t zcris » →
     * t'écris), else the word alone. First what was typed, then what is written instead.
     */
    fun withElision(before: CharSequence?, typed: String, fixed: String): Pair<String, String> {
        val lone = before?.let { loneElision(it) } ?: return typed to fixed
        if (!Speller.startsVowel(fixed)) return typed to fixed
        // Not « j a » (nothing French), as at the space (Corrector).
        if (lone.lowercase() in setOf("c", "d", "j", "s") && norm(fixed) in setOf("a", "à")) return typed to fixed
        return "$lone $typed" to "$lone'$fixed"
    }
}
