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
 *    « toute a l'heure » → tout à l'heure, À demain, plus à, after a verb: « passer à », « on se voit à »,
 *    « des pâtes à la crème »); « il a », « on a », « y a », « n'a » and anything not in the list are left as typed;
 *  - « des que » → dès que;
 *  - after a subject (« je t' », « il »), the verb conjugated, never a past participle (« Je t'appele » →
 *    t'appelle, not t'appelé);
 *  - « y » glued to the next word by a missed space, only after « n' », « j' »… or a subject (« n'yen » → n'y en);
 *  - an apostrophe left at a word's end that no French word takes there (« donne' » → donne);
 *  - « ne … pas » with its « ne » one key away (« ça ke ser fera pas » → ça ne se fera pas), and « tout » one key
 *    away before what only « tout » goes before (« tour seul » → tout seul).
 * All of it as one change, so that one ⌫ puts back what was typed.
 *
 * « Corrections sûres » ([atEnd] with safe on: Réglages › Clavier, on even without « Correction des mots »): only
 * what puts back accents and apostrophes that have one way, never a word changed for another (no slip one key away,
 * no other verb form, no space or letter added): the hand list's accents and apostrophes, a lone letter before a
 * vowel (« l heure » → l'heure, « mnenerve » → m'énerve), the accents with one way, « j'ai lance » → j'ai lancé,
 * « a » or « à » in its sure cases, « dès que ».
 */
object InContext {

    /**
     * The change to make at the end of [word] (the last word of [before], the text before the cursor,
     * as [lastWord] reads it), or null. [kept]: the word put back with ⌫ just before (not changed again).
     * Without a dictionary ([speller] null): the hand list alone, as before. [safe]: « Corrections sûres » only
     * (accents and apostrophes, see above).
     */
    fun atEnd(
        before: CharSequence, word: String?, speller: Speller?, learned: Learned?, kept: String?, grammar: Grammar? = null,
        safe: Boolean = false,
    ): Corrector.Fix? {
        val text = before.toString()
        // « donne' » then a space or a mark: the apostrophe (just above the full stop) touched by mistake, dropped.
        if (speller != null && !safe) strayApostrophe(text, speller, learned, kept)?.let { return it }
        var fix = Corrector.fixLast(text, kept)
        // « t en » → t'en, « qu,on » → qu'on: only when the word after the apostrophe is French (« j azerty » stays
        // as typed), or, right after its subject, a verb one key away (« Je l actice » → l'active; not when safe:
        // another word). The comma read as an apostrophe only with the dictionary there to check it.
        val hand = fix
        fix = when {
            hand == null -> null
            ' ' in hand.word || ',' in hand.word -> when {
                speller != null -> elisionChecked(text, hand, speller, learned, if (safe) null else grammar)
                ',' in hand.word -> null
                else -> hand
            }
            // Safe: from the hand list only accents and apostrophes (not « cment » → comment, « parceque » → parce que).
            safe && !onlyMarks(hand.word, hand.replacement) -> null
            else -> hand
        }
        // « mnenerve » → m'énerve, « jnai » → j'ai: the apostrophe's neighbour « n » touched for it.
        if (fix == null && word != null && speller != null) fix = nForApostrophe(text, word, speller, learned, kept)
        // « n'yen » → n'y en: the space after « y » missed. Checked before the accents: « yen » is a word (the
        // currency) and would be left as it is, but never after « n' » or « il ».
        if (fix == null && word != null && word.lowercase() != kept && !safe) fix = yGlued(text, word)
        if (fix == null && word != null && word.lowercase() != kept && speller != null) {
            // After a subject, the verb's own form first (« Je t'appele » → appelle); and never the participle
            // the accents alone would make there (« appelé »): left to the proposals instead.
            fix = (if (safe) null else grammar?.let { finiteVerb(text, word, speller, it) }?.let { Corrector.Fix(word, it) })
                ?: speller.accents(word)?.takeUnless { participleAfterSubject(text, word, it) }?.let { Corrector.Fix(word, it) }
                ?: Learned.wordBefore(text, word)?.let { prev -> speller.accentsAfter(word, prev, learned) }?.let { Corrector.Fix(word, it) }
                ?: grammar?.let { participleAfterAux(text, word, speller, it) }?.let { Corrector.Fix(word, it) }
        }
        val now = fix?.let { text.dropLast(it.word.length) + it.replacement } ?: text
        // The words before the one just ended, read with it: a set phrase (« au fut et a mesure »), an infinitive after
        // « je vais » (« t'écrite » → t'écrire), a determiner one key away before a noun (« avec min clavier » → mon),
        // a subject one key away before its verb (« ru vois » → tu vois). Safe: only a set phrase missing its accents.
        val around = (if (speller != null) setPhrase(now, slips = !safe) ?: (if (safe) null else toutFrame(now)) else null)
            ?: if (speller != null && grammar != null && !safe) {
                infinitiveAfterAller(now, speller, grammar) ?: determinerSlip(now, speller, grammar) ?: subjectSlip(now, text.length, speller, grammar)
                    ?: neFrame(now, speller, learned, grammar)
            } else null
        val base = around ?: now
        val withA = (accentOnA(base, text.length, grammar) ?: accentOnDes(base))?.let { aBeforeTout(it) ?: it }
            ?: aBeforeTout(base) ?: around ?: return fix
        // One change from the start of the first word touched: the « a » before, or the word just ended.
        var start = 0
        while (start < text.length && start < withA.length && text[start] == withA[start]) start++
        while (start > 0 && isWordChar(text[start - 1])) start--
        val typed = text.substring(start)
        if (typed.lowercase() == kept) return fix
        return Corrector.Fix(typed, withA.substring(start))
    }

    /**
     * [text] ends with a word and an apostrophe that no French word takes there (« ça donne' »): the apostrophe key,
     * right above the full stop, touched by mistake. The word without it, or null. Never after a letter that loses its
     * vowel (« l' », « qu' », « jusqu' », « aujourd' »: the rest of the word may follow), nor when the letters are not a
     * word (or one of hers), nor when it closes a quote opened by another one (« 'bonjour' »), nor when put back
     * with ⌫ ([kept]).
     */
    private fun strayApostrophe(text: String, speller: Speller, learned: Learned?, kept: String?): Corrector.Fix? {
        val mark = text.lastOrNull() ?: return null
        if (mark != '\'' && mark != '’') return null
        val word = text.dropLast(1).takeLastWhile { it.isLetter() }
        if (word.isEmpty()) return null
        val typed = word + mark
        if (typed.lowercase() == kept || norm(word) in STAYS_ELIDED) return null
        if (!speller.isWord(word) && learned?.knows(word) != true) return null
        // An apostrophe that opened a quote before (« 'bonjour' »): this one closes it, it stays.
        val head = text.dropLast(typed.length)
        if (head.indices.any { i -> (head[i] == '\'' || head[i] == '’') && (i == 0 || head[i - 1].isWhitespace() || head[i - 1] in "(«\"“") }) return null
        return Corrector.Fix(typed, word)
    }

    /** What an apostrophe really ends (a lost vowel: l', qu', jusqu', aujourd'…): never taken for a slip. */
    private val STAYS_ELIDED = setOf(
        "c", "d", "j", "l", "m", "n", "s", "t", "qu", "jusqu", "lorsqu", "puisqu", "quoiqu", "quelqu", "presqu", "aujourd",
    )

    /**
     * [fix] joins a lone letter to the next word: kept when that word is French (its accents put back), or, right
     * after a subject, a verb of its person one key away (« Je l actice » → l'active); else null. [text]: all before.
     */
    private fun elisionChecked(text: String, fix: Corrector.Fix, speller: Speller, learned: Learned?, grammar: Grammar?): Corrector.Fix? {
        val cut = fix.replacement.indexOf('\'')
        if (cut < 0) return fix
        val head = fix.replacement.substring(0, cut + 1)
        val next = fix.replacement.substring(cut + 1)
        val fixed = when {
            speller.isWord(next) || learned?.knows(next) == true -> next
            else -> speller.accents(next)
                ?: verbAfterPronoun(head, next, speller)
                ?: grammar?.let { verbOneKeyAway(text.dropLast(fix.word.length) + head, next, speller, it) }
                ?: return null
        }
        return Corrector.Fix(fix.word, head + fixed)
    }

    /**
     * [word] (not a word) right after its subject and the little words between (« Je l' » then « actice »): the one
     * verb of that person it makes with one letter on the key beside (accents put back too), or null. Only a handful
     * of strings are tried (no search: this runs as the space is typed).
     */
    private fun verbOneKeyAway(head: String, word: String, speller: Speller, grammar: Grammar): String? {
        if (word.length < 3 || speller.isWord(word)) return null
        val words = Grammar.tokens(head)
        if (words.takeLastWhile { it in SUBJECT || it in CLITIC }.none { it in SUBJECT }) return null
        val person = grammar.person(head) ?: return null
        val lower = Speller.fold(norm(word))
        val found = LinkedHashSet<String>()
        for (i in lower.indices) for (c in Speller.besideKeys(lower[i])) {
            val tried = lower.substring(0, i) + c + lower.substring(i + 1)
            for (f in speller.spellings(tried)) if (grammar.agrees(f, person)) found += f
        }
        return found.singleOrNull()?.let { shapedAs(it, word) }
    }

    /** [form] with the capitals of [typed]: all of them, or the first. */
    private fun shapedAs(form: String, typed: String): String = when {
        typed.length > 1 && typed.all { !it.isLetter() || it.isUpperCase() } -> form.uppercase()
        typed.first().isUpperCase() -> form.replaceFirstChar { it.uppercase() }
        else -> form
    }

    /**
     * Set phrases that only ever go one way: typed with their accents missing or one letter on the key beside in a
     * word or two (« au fut et a mesure »), the whole phrase is written right. Long ones only (three words or more):
     * a slip in a short one could be meant.
     */
    private val PHRASES = listOf(
        "au fur et à mesure", "de temps en temps", "tant bien que mal", "petit à petit", "d'ores et déjà",
    ).map { it.split(' ') }

    /**
     * The last [n] words of [text] (letters and apostrophes), each with where it starts, when one space alone
     * stands between each two; else null.
     */
    private fun lastWords(text: String, n: Int): List<Pair<Int, String>>? {
        val out = ArrayList<Pair<Int, String>>()
        var end = text.length
        repeat(n) { k ->
            var start = end
            while (start > 0 && isWordChar(text[start - 1])) start--
            if (start == end || !text[start].isLetter()) return null
            out.add(0, start to text.substring(start, end))
            if (k < n - 1) {
                if (start < 2 || text[start - 1] != ' ' || text[start - 2] == ' ') return null
                end = start - 1
            }
        }
        return out
    }

    /**
     * [text] ends with one of [PHRASES], a few slips in it ([slips] false: its accents only): the text with the phrase
     * written right, else null.
     */
    private fun setPhrase(text: String, slips: Boolean = true): String? {
        for (phrase in PHRASES) {
            val typed = lastWords(text, phrase.size) ?: continue
            var slipped = 0
            var differs = false
            var ok = true
            for ((k, pair) in typed.withIndex()) {
                val t = norm(pair.second)
                val p = phrase[k]
                when {
                    t == p -> {}
                    Speller.fold(t) == Speller.fold(p) -> differs = true
                    t.length >= 3 && oneKeyAway(t, p) -> { differs = true; slipped++ }
                    else -> ok = false
                }
            }
            if (!ok || !differs || slipped > 2 || (!slips && slipped > 0)) continue
            val start = typed.first().first
            val written = typed.mapIndexed { k, (_, t) -> if (t.first().isUpperCase()) phrase[k].replaceFirstChar { it.uppercase() } else phrase[k] }
            return text.substring(0, start) + written.joinToString(" ")
        }
        return null
    }

    /** What « tout » is said before (« tout seul »): typed one key away (« tour seul »), it is « tout ». */
    private val TOUT_BEFORE = setOf("seul", "seule", "seuls", "seules")

    /** The same, two words long (« tout à fait », « tout de suite »), as typed → as written. */
    private val TOUT_BEFORE_TWO = mapOf(
        "à fait" to "à fait", "a fait" to "à fait", "de suite" to "de suite", "le monde" to "le monde",
        "à coup" to "à coup", "a coup" to "à coup",
    )

    /** What « tour » the noun follows (« un tour seul », « à mon tour »): there it stays. */
    private val NOUN_BEFORE = setOf("à", "chaque", "quel", "quelle", "demi", "mi", "premier", "dernier", "grand", "petit", "beau", "même", "autre")

    /**
     * [text] ends with a word one key away from « tout » (« tour »: r beside t), not a form of « tout » itself, then
     * what only « tout » goes before (« seul », « à fait », « de suite »): the text with « tout », else null. Never after
     * a determiner or what a noun follows (« un tour seul », « à mon tour », « le tour de suite »): « tour » is a word.
     */
    private fun toutFrame(text: String): String? {
        for (n in 2..3) {
            val ws = lastWords(text, n) ?: continue
            val after = ws.drop(1).joinToString(" ") { norm(it.second) }
            val written = if (n == 2) after.takeIf { it in TOUT_BEFORE } else TOUT_BEFORE_TWO[after]
            if (written == null) continue
            val (xAt, x) = ws[0]
            val nx = norm(x)
            if (nx in setOf("tout", "tous", "toute", "toutes") || x.any { !it.isLetter() } || !oneKeyAway(nx, "tout")) continue
            val prev = Learned.wordBefore(text.substring(0, xAt + x.length), x)?.let(::norm)
            if (prev != null && (prev in DETERMINERS || prev in NOUN_BEFORE)) continue
            val rest = if (n == 2) ws[1].second else written.split(' ').mapIndexed { k, w -> if (ws[k + 1].second.first().isUpperCase()) w.replaceFirstChar { it.uppercase() } else w }.joinToString(" ")
            return text.substring(0, xAt) + shapedAs("tout", x) + " " + rest
        }
        return null
    }

    /** The words that close « ne … »: « ne … pas », « ne … plus », « ne … jamais », « ne … rien ». */
    private val NE_CLOSERS = setOf("pas", "plus", "jamais", "rien")

    /** What « ne » follows at the start of its verb's group (« ça ne se fera pas », « il ne viendra pas »). */
    private val NE_AFTER by lazy { SUBJECT + setOf("ça", "cela", "ce", "nous", "vous", "qui") }

    /** The pronouns that come between « ne » and its verb (« ne se », « ne le », « n'y »), without apostrophe. */
    private val NE_CLITICS = listOf("me", "te", "se", "le", "la", "les", "lui", "leur", "y", "en", "nous", "vous")

    /**
     * [text] ends with « ne … pas » around a verb, its « ne » mistyped: a subject (« ça »), a two-letter word that is
     * not one, one key away from « ne » (« ke »: k beside n), perhaps pronouns, a verb, then « pas » (or plus, jamais,
     * rien). The text with « ne », and each pronoun between that is not a word put right when only one pronoun is one
     * slip away (« ser » → se: one letter too many). « ça ke fera » without « pas » after, or anything already right:
     * null.
     */
    private fun neFrame(text: String, speller: Speller, learned: Learned?, grammar: Grammar): String? {
        for (n in 4..6) {
            val ws = lastWords(text, n) ?: continue
            if (ws.any { (_, w) -> w.any { !it.isLetter() } }) continue
            if (norm(ws.last().second) !in NE_CLOSERS) continue
            val verb = norm(ws[n - 2].second)
            if (!speller.isWord(verb) || !grammar.isVerb(verb) || verb in CLITIC) continue
            if (norm(ws[0].second) !in NE_AFTER) continue
            val x = ws[1].second
            val nx = norm(x)
            val known = { w: String -> speller.isWord(w) || learned?.knows(w) == true }
            val ne = when {
                nx == "ne" -> "ne"
                nx.length == 2 && !known(nx) && oneKeyAway(nx, "ne") -> shapedAs("ne", x)
                else -> continue
            }
            var changed = ne != x
            val between = ArrayList<String>()
            var ok = true
            for (k in 2 until n - 2) {
                val y = ws[k].second
                val ny = norm(y)
                if (ny in NE_CLITICS) { between += y; continue }
                if (known(ny)) { ok = false; break }
                val c = NE_CLITICS.filter { oneSlip(ny, it) }.singleOrNull()
                if (c == null) { ok = false; break }
                between += shapedAs(c, y)
                changed = true
            }
            if (!ok || !changed) continue
            val start = ws[1].first
            val end = ws[n - 2].first
            return text.substring(0, start) + (listOf(ne) + between).joinToString(" ") + " " + text.substring(end)
        }
        return null
    }

    /** [typed] is [word] with one letter too many, two swapped, or one on the key right beside. */
    private fun oneSlip(typed: String, word: String): Boolean {
        if (oneKeyAway(typed, word)) return true
        if (typed.length == word.length + 1) return typed.indices.any { typed.removeRange(it, it + 1) == word }
        if (typed.length == word.length && typed.length >= 2) {
            val diff = typed.indices.filter { typed[it] != word[it] }
            return diff.size == 2 && diff[1] == diff[0] + 1 && typed[diff[0]] == word[diff[1]] && typed[diff[1]] == word[diff[0]]
        }
        return false
    }

    /** The forms of « aller » that an infinitive follows (« je vais écrire »). */
    private val ALLER = setOf("vais", "vas", "va", "allons", "allez", "vont")

    /**
     * [text] ends with a subject, a form of « aller », perhaps little words (« je vais t' »), then a word that is not
     * an infinitive but is one key away from one, and only one (« écrite » → écrire: t beside r). The text with the
     * infinitive, else null. « je vais bien », « ça va vite » are left: no infinitive there.
     */
    private fun infinitiveAfterAller(text: String, speller: Speller, grammar: Grammar): String? {
        val word = text.takeLastWhile { it.isLetter() }
        if (word.length < 3) return null
        val head = text.dropLast(word.length)
        val words = Grammar.tokens(head)
        val clitics = words.takeLastWhile { it in CLITIC }
        val rest = words.dropLast(clitics.size)
        if (rest.size < 2 || rest.last() !in ALLER || rest[rest.size - 2] !in SUBJECT) return null
        // The words just before are really there as read (« je vais t' » or « je vais t'» then the word).
        if (head.isNotEmpty() && !head.last().isWhitespace() && head.last() != '\'' && head.last() != '’') return null
        if (grammar.isInfinitive(word)) return null
        val lower = Speller.fold(norm(word))
        val found = LinkedHashSet<String>()
        for (i in lower.indices) for (c in Speller.besideKeys(lower[i])) {
            val tried = lower.substring(0, i) + c + lower.substring(i + 1)
            for (f in speller.spellings(tried)) if (grammar.isInfinitive(f)) found += f
        }
        val inf = found.singleOrNull() ?: return null
        return head + shapedAs(inf, word)
    }

    /** Determiners (and the gender, number they ask: m, f or -; s, p or -) one may be typed one key away from. */
    private val DETERMINERS: Map<String, String> = buildMap {
        for (d in listOf("mon", "ton", "son", "notre", "votre", "leur")) put(d, "-s")
        for (d in listOf("ma", "ta", "sa", "la", "une", "cette")) put(d, "fs")
        for (d in listOf("le", "un", "du", "au", "ce", "cet")) put(d, "ms")
        for (d in listOf("mes", "tes", "ses", "nos", "vos", "leurs", "les", "des", "ces", "aux")) put(d, "-p")
    }

    /** What a determiner follows, where « min » or « tin » cannot be meant as they are. */
    private val PREPOSITIONS = setOf(
        "avec", "pour", "dans", "sur", "sous", "de", "à", "par", "chez", "sans", "vers", "contre", "entre", "depuis", "après", "avant", "malgré",
    )

    /**
     * [text] ends with a preposition or a verb, a rare word one key away from one determiner only, then a noun that
     * determiner fits (« avec min clavier » → mon clavier, i beside o). The text with the determiner, else null.
     * « 5 min », « la min » are left: no preposition or verb before them.
     */
    private fun determinerSlip(text: String, speller: Speller, grammar: Grammar): String? {
        val three = lastWords(text, 3) ?: return null
        val (xAt, x) = three[1]
        val noun = three[2].second
        if (x.any { !it.isLetter() } || noun.any { !it.isLetter() }) return null
        val p = norm(three[0].second).substringAfterLast('\'')
        val nx = norm(x)
        if (nx in DETERMINERS || nx in SUBJECT || nx in CLITIC || speller.frequency(nx) > RARE) return null
        if (p !in PREPOSITIONS && !(grammar.isVerb(p) && !grammar.isNounOrAdjective(p))) return null
        val kinds = grammar.nounKinds(noun)
        if (kinds.isEmpty()) return null
        val det = DETERMINERS.keys.filter { d -> d.length == nx.length && oneKeyAway(nx, d) }
            .filter { d -> val gn = DETERMINERS.getValue(d); kinds.any { fitsKind(it, gn) } }
            .singleOrNull() ?: return null
        return text.substring(0, xAt) + shapedAs(det, x) + text.substring(xAt + x.length)
    }

    private fun fitsKind(have: String, want: String) =
        (want[0] == '-' || have[0] == '-' || have[0] == want[0]) && (want[1] == '-' || have[1] == '-' || have[1] == want[1])

    /** The subject pronouns a sentence may start with, one key away from what was typed (« ru » → tu). */
    private val PRONOUNS = listOf("je", "tu", "il", "elle", "on", "nous", "vous", "ils", "elles")

    /**
     * [text] ends with a sentence's first word, rare or not a word, one key away from one subject pronoun only, and
     * a verb of that pronoun's person (« ru vois » → tu vois, r beside t). The text with the pronoun, else null.
     * « Le ru coule » is left: « ru » is not the first word there.
     */
    private fun subjectSlip(text: String, whole: Int, speller: Speller, grammar: Grammar): String? {
        val two = lastWords(text, 2) ?: return null
        val (xAt, x) = two[0]
        val verb = two[1].second
        if (x.any { !it.isLetter() } || verb.any { !it.isLetter() }) return null
        val nx = norm(x)
        if (nx in SUBJECT || nx in CLITIC || nx in DETERMINERS || speller.frequency(nx) > RARE) return null
        val before = text.substring(0, xAt)
        val opens = opensSentence(before, whole) || before.trimEnd().endsWith(",")
        if (!opens) return null
        val subject = PRONOUNS.filter { s -> s.length == nx.length && oneKeyAway(nx, s) }
            .filter { s -> grammar.person(s)?.let { grammar.agrees(verb, it) } == true }
            .singleOrNull() ?: return null
        return before + shapedAs(subject, x) + text.substring(xAt + x.length)
    }

    /** A word this common or less may be a slip for a little word one key away (« min » 9, « ru » 5). */
    private const val RARE = 10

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

    /**
     * After these, « a » is always « à » (« merci à », « c'est à », « je vais à », « il n'y en a plus à la maison »):
     * « a » the verb never follows them.
     */
    private val BEFORE_GRAVE = setOf("merci", "c'est", "est", "suis", "es", "sont", "vais", "vas", "va", "plus")

    /** The subjects a verb follows (« je », « il »…), for [person]-free checks here. Not « nous », « vous »: also objects. */
    private val SUBJECT = setOf("je", "j'", "tu", "il", "elle", "on", "ils", "elles")

    /** Between a subject and its verb: « ne » and the object pronouns (« je ne te le »). */
    private val CLITIC = setOf("ne", "n'", "me", "m'", "te", "t'", "se", "s'", "le", "la", "les", "l'", "lui", "leur", "y", "en", "nous", "vous")

    /** These never come right before a participle: « m' », « t' », « s' » are always pronouns (unlike « l' »: l'invité). */
    private val PRONOUN_ONLY = setOf("me", "m'", "te", "t'", "se", "s'")

    /**
     * Words that make what follows a clause of its own (« celui qui gagne a droit », « ce que je veux a changé »):
     * a verb after them may be the subject's, so « a » there is the verb. A verb rule ([verbBeforeA]) stops at them.
     */
    private val RELATIVE = setOf("qui", "que", "qu'", "dont", "où", "quoi", "lorsqu'", "puisqu'", "quand", "si", "ce")

    /** Verb forms that also join two verbs (« il a mangé puis a dormi », « soit a = 3 »): never a sign of « à ». */
    private val NOT_BEFORE_GRAVE = setOf("puis", "soit", "a", "as", "ai", "avons", "avez", "ont")

    /** After « à la », these make a dish (« des pâtes à la crème »): « X a la crème » is « à », the verb never comes. */
    private val DISH_AFTER = setOf(
        "crème", "vanille", "chantilly", "carbonara", "bolognaise", "provençale", "normande", "menthe",
        "fraise", "framboise", "pistache", "moutarde", "tomate",
    )

    /**
     * Dishes « à la crème » is said of, put back when the word typed before it is one key away from one
     * (« des payes à la crème » → des pâtes: y beside t). A short list: only these, never another word.
     */
    private val DISHES = listOf("pâtes", "pâte", "tarte", "tartes", "crêpe", "crêpes", "gaufre", "gaufres", "glace", "glaces")

    /** The determiners a dish follows (« des pâtes »): only after one is a word taken for a dish. */
    /** What « X a la crème » may be said of: « à » then (« un poulet a la crème » → à), never after anything else. */
    private val FOODS = DISHES + listOf(
        "poulet", "escalope", "escalopes", "fraises", "framboises", "champignons", "moules", "gratin", "soupe", "sauce",
        "café", "chocolat", "thé", "riz", "poisson", "saumon", "veau", "flan", "chou", "choux", "éclair", "éclairs",
        "gâteau", "gâteaux", "yaourt", "yaourts", "dessert", "desserts",
    )

    private val DISH_DETERMINER = setOf("des", "les", "de", "mes", "tes", "ses", "nos", "vos", "ces", "une", "la", "ma", "ta", "sa", "cette", "leurs", "deux")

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
    private fun accentOnA(text: String, whole: Int, grammar: Grammar? = null): String? {
        val last = token(text)
        if (last.isEmpty() || !last.last().isLetter()) return null
        val lower = norm(last)
        if (lower in DISH_AFTER) dish(text, last)?.let { return it }
        // « jusqu'a » (or « jusqu a », joined just before): always « jusqu'à ».
        if (lower == "jusqu'a") return text.dropLast(1) + grave(last.last())
        if (lower == "a") {
            // « Merci, a »: the comma hides the word before ([Learned.wordBefore] stops there), but after
            // « merci » the verb never comes, comma or not (« Merci, à tout à l'heure »). Only « merci ».
            val typedPrev = Learned.wordBefore(text, last)
            val prev = typedPrev?.let(::norm) ?: if (afterMerciComma(text.dropLast(last.length))) "merci" else return null
            if (prev in BEFORE_GRAVE) return text.dropLast(1) + grave(last.last())
            // After a verb (« tu peux passer a », « on se voit a ») the verb « a » cannot come: its subject is not there.
            if (typedPrev != null && grammar != null && verbBeforeA(text.dropLast(last.length), typedPrev, grammar)) return text.dropLast(1) + grave(last.last())
            return null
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

    /**
     * [prev] (the word just before « a », as typed, at the end of [head]) is a verb that « a » the verb cannot
     * follow: « passer a », « je passe a », « on se voit a ». Only when sure:
     *  - a verb ([Grammar.isVerb]); one that is also a noun or adjective (« passe », « porte ») only right after
     *    its subject (« je passe a », not « la passe a »);
     *  - not with a capital (a name, or the sentence's first word: « Voyager a du bon »), not the sentence's
     *    first word at all, not « puis », « soit » nor « avoir » itself;
     *  - no « qui », « que », « ce »… in the words just before (« celui qui gagne a droit »: there « a » is the verb).
     */
    private fun verbBeforeA(head: String, prev: String, grammar: Grammar): Boolean {
        if (prev.first().isUpperCase()) return false
        val p = norm(prev)
        if (p in NOT_BEFORE_GRAVE || !grammar.isVerb(p)) return false
        val words = Grammar.tokens(head)
        if (words.size < 2 || words.last() != p) return false
        val earlier = words.dropLast(1)
        if (earlier.takeLast(4).any { it in RELATIVE }) return false
        if (grammar.isNounOrAdjective(p)) {
            val run = earlier.takeLastWhile { it in SUBJECT || it in CLITIC }
            if (run.none { it in SUBJECT }) return false
        }
        return true
    }

    /**
     * [text] ends with « X a la crème » (or another of [DISH_AFTER]): « à », and X made the dish one key away
     * when it is not one already (« des payes a la crème » → des pâtes à la crème). Not after a subject
     * (« elle a la crème », « on a la vanille »), a name or the sentence's first word. The text rewritten, or null.
     */
    private fun dish(text: String, last: String): String? {
        val upToLa = text.dropLast(last.length)
        val la = Learned.wordBefore(text, last) ?: return null
        if (norm(la) != "la") return null
        val beforeLa = upToLa.trimEnd().dropLast(la.length)
        val upToA = text.dropLast(last.length).trimEnd()
        val a = Learned.wordBefore(upToA, la) ?: return null
        if (norm(a) != "a" && norm(a) != "à") return null
        val x = Learned.wordBefore(beforeLa.trimEnd(), a) ?: return null
        if (x.first().isUpperCase() || norm(x) in SUBJECT || norm(x) in CLITIC || norm(x) in RELATIVE || norm(x) in setOf("ça", "cela", "personne", "tout", "rien")) return null
        val beforeA = beforeLa.trimEnd().dropLast(a.length)
        val beforeX = beforeA.trimEnd().dropLast(x.length)
        val det = Learned.wordBefore(beforeA.trimEnd(), x)?.let(::norm)
        // The dish meant: only after a determiner (« des payes »), one key away from the word typed, never a word of the list.
        val meant = if (det in DISH_DETERMINER && norm(x) !in DISHES) DISHES.firstOrNull { oneKeyAway(norm(x), it) } else null
        val newX = meant?.let { m -> if (x.first().isUpperCase()) m.replaceFirstChar { it.uppercase() } else m } ?: x
        if (newX == x && a.single() != 'a' && a.single() != 'A') return null
        // Only a food: « mon fils a la crème (solaire) » is the verb.
        if (norm(newX) !in FOODS) return null
        val gapXA = beforeA.substring(beforeX.length + x.length)
        val gapALa = beforeLa.substring(beforeA.length + a.length)
        return beforeX + newX + gapXA + grave(a.single()) + gapALa + text.substring(beforeLa.length)
    }

    /** [typed] and [word] differ by one letter only, on keys right beside each other (accents left aside). */
    private fun oneKeyAway(typed: String, word: String): Boolean {
        val t = Speller.fold(typed)
        val w = Speller.fold(word)
        if (t.length != w.length) return false
        val diff = t.indices.filter { t[it] != w[it] }
        return diff.size == 1 && Speller.besideKey(t[diff[0]], w[diff[0]])
    }

    /**
     * [text] ends with « des que » (or « des qu'il »…): « dès que », the only way these two go together. The text
     * rewritten, or null.
     */
    private fun accentOnDes(text: String): String? {
        val last = token(text)
        val lower = norm(last)
        if (lower != "que" && !(lower.startsWith("qu'") && lower.length > 3)) return null
        val head = text.dropLast(last.length)
        val des = Learned.wordBefore(text, last) ?: return null
        if (norm(des) != "des") return null
        val upTo = head.trimEnd().dropLast(des.length)
        return upTo + des[0] + (if (des[1].isUpperCase()) "ÈS" else "ès") + head.substring(upTo.length + des.length) + last
    }

    /**
     * [word] (at the end of [text], not a word) right after its subject (« Je t' », « il »): its conjugated form
     * of that person, when only one is found with its letters (accents put back, or one consonant doubled:
     * « appele » → appelle, « jete » → jette). Null otherwise.
     */
    private fun finiteVerb(text: String, word: String, speller: Speller, grammar: Grammar): String? {
        if (speller.isWord(word) || !text.endsWith(word)) return null
        val head = text.dropLast(word.length)
        val words = Grammar.tokens(head)
        if (words.takeLastWhile { it in SUBJECT || it in CLITIC }.none { it in SUBJECT }) return null
        val person = grammar.person(head) ?: return null
        val lower = norm(word)
        val tries = LinkedHashSet<String>().apply {
            add(lower)
            for (i in lower.indices) if (lower[i] in DOUBLED) add(lower.substring(0, i + 1) + lower.substring(i))
        }
        val forms = tries.flatMap { speller.spellings(it) }.distinct().filter { grammar.agrees(it, person) }
        // None with these letters: one letter on the key beside (« Je l'actice » → active), when only one verb fits.
        if (forms.isEmpty()) return verbOneKeyAway(head, word, speller, grammar)
        val form = forms.singleOrNull() ?: return null
        return when {
            word.length > 1 && word.all { !it.isLetter() || it.isUpperCase() } -> form.uppercase()
            word.first().isUpperCase() -> form.replaceFirstChar { it.uppercase() }
            else -> form
        }
    }

    /** The consonants French doubles inside a verb (appelle, jette, prennent…). */
    private const val DOUBLED = "lntmsrpcf"

    /**
     * [fixed] (what the accents would make of [word], the last word of [text]) is a past participle (« appelé »)
     * right after a subject or a pronoun only a verb follows (« je », « t' », « il me »): never written there.
     * « l' », « le », « la », « les » alone are not enough (« l'invité », « le blessé »).
     */
    private fun participleAfterSubject(text: String, word: String, fixed: String): Boolean {
        val f = fixed.lowercase()
        if (!(f.endsWith("é") || f.endsWith("ée") || f.endsWith("és") || f.endsWith("ées"))) return false
        if (!text.endsWith(word)) return false
        val words = Grammar.tokens(text.dropLast(word.length))
        val run = words.takeLastWhile { it in SUBJECT || it in CLITIC }
        return run.any { it in SUBJECT } || words.lastOrNull() in PRONOUN_ONLY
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

    /** The apostrophes that are always a pronoun's: a verb follows them, never its participle (« m'énerve », not m'énervé). */
    private val PRONOUN_APOSTROPHE = setOf("m'", "t'", "s'")

    /**
     * [word] (not a word) right after « m' », « t' » or « s' » ([head]), its accents taking several ways (« enerve »:
     * énerve, énervé): the one that is not a participle, when only one is left (a participle never comes there). Else null.
     */
    private fun verbAfterPronoun(head: String, word: String, speller: Speller): String? {
        if (norm(head) !in PRONOUN_APOSTROPHE) return null
        val forms = speller.spellings(word).filterNot { f -> val l = f.lowercase(); l.endsWith("é") || l.endsWith("ée") || l.endsWith("és") || l.endsWith("ées") }
        return forms.singleOrNull()?.let { shapedAs(it, word) }
    }

    /** [typed] and [written] are the same letters, only accents, cedillas, œ and apostrophes apart (« ca » → ça, « jai » → j'ai). */
    private fun onlyMarks(typed: String, written: String): Boolean {
        fun bare(s: String) = Speller.fold(s.lowercase()).filter { it != '\'' && it != '’' }
        return bare(typed) == bare(written)
    }

    /** The letters that lose their vowel, glued to the next word by the apostrophe's neighbour « n » (« mnenerve »). */
    private val BEFORE_N_APOSTROPHE = listOf("qu", "c", "d", "j", "l", "m", "n", "s", "t")

    /**
     * [word] (just ended, at the end of [text]) is a letter that loses its vowel, « n » (the key just left of the
     * apostrophe, touched for it), then a word starting with a vowel (« mnenerve », « jnai », « qunil »): that letter,
     * its apostrophe and the word (its accents put back when they have one way: m'énerve), or null. Only when [word] is
     * not a word (nor one of hers) and the rest is one: « snob », « snif » stay. Never « j'a », « c'a ».
     */
    private fun nForApostrophe(text: String, word: String, speller: Speller, learned: Learned?, kept: String?): Corrector.Fix? {
        if (!text.endsWith(word) || word.length < 4 || norm(word) == kept || word.any { !it.isLetter() }) return null
        val previous = text.getOrNull(text.length - word.length - 1)
        if (previous != null && !previous.isWhitespace() && previous !in "(«\"“[") return null
        if (speller.isWord(word) || learned?.knows(word) == true) return null
        val lower = norm(word)
        for (head in BEFORE_N_APOSTROPHE) {
            if (!lower.startsWith(head + "n")) continue
            val rest = word.substring(head.length + 1)
            if (rest.length < 2 || !Speller.startsVowel(rest)) continue
            // « mninuit »: a stray « n » in a word (minuit), not an apostrophe.
            val without = word.substring(0, head.length) + rest
            if (speller.isWord(without) || speller.accents(without) != null || learned?.knows(without) == true) continue
            val fixed = if (speller.isWord(rest) || learned?.knows(rest) == true) rest
                else speller.accents(rest) ?: verbAfterPronoun("$head'", rest, speller) ?: continue
            // A common word only (« inuit », « ion » are not what comes after « m' », « l' »).
            if (learned?.knows(rest) != true && speller.frequency(fixed) < N_APOSTROPHE_FREQ) continue
            if (head in setOf("c", "d", "j", "s") && norm(fixed) in setOf("a", "à")) continue
            return Corrector.Fix(word, word.substring(0, head.length) + "'" + fixed)
        }
        return null
    }

    /** What the word after « m' », « l' »… read from « n » must be at least as common (0 to 20). */
    private const val N_APOSTROPHE_FREQ = 8

    /** The forms of « avoir » a past participle follows (« j'ai lancé », « ça n'a pas marché »). */
    private val AVOIR = setOf("ai", "as", "a", "avons", "avez", "ont")

    /** What « avoir » has before it as its subject, for [participleAfterAux]. */
    private val AUX_SUBJECT = setOf("je", "j'", "tu", "il", "elle", "on", "nous", "vous", "ils", "elles", "ça", "cela", "qui", "rien", "personne", "tout")

    /** Between that subject and « avoir »: « ne » and the object pronouns (« je ne l'ai pas »), never « y » (« il y a »). */
    private val AUX_CLITIC = setOf("ne", "n'", "me", "m'", "te", "t'", "le", "la", "les", "l'", "lui", "leur", "en", "nous", "vous")

    /** Between « avoir » and its participle: « pas », « jamais », « bien »… (two at most). */
    private val AUX_ADVERB = setOf(
        "pas", "plus", "jamais", "rien", "bien", "déjà", "deja", "tout", "toujours", "encore", "vraiment", "trop", "mal",
        "beaucoup", "enfin", "aussi", "même", "juste", "presque", "souvent", "vite", "finalement", "point",
        // « pas » as written quickly (« j'ai ps compris »).
        "ps",
    )

    /**
     * After « avoir », these are said as nouns (« j'ai envie », « j'ai hâte », « j'ai danse ce soir », « j'ai colle »):
     * never made a participle, even when an -er verb has one (envié, hâté, dansé…).
     */
    private val NOT_PARTICIPLE = setOf(
        "envie", "hate", "affaire", "classe", "greve", "garde", "danse", "pause", "charge", "trace", "cause", "marre", "boxe",
        "fete", "colle", "visite", "controle", "escalade", "repete", "rage", "chance", "bourse", "carte", "peine", "honte",
        "rendez", "tendance", "confiance", "coutume", "raison", "mine", "plage", "piscine", "messe", "sieste", "pratique",
    ).map { Speller.fold(it) }.toSet()

    /**
     * [word] (at the end of [text], an -er verb's present: « lance », « marche ») right after « avoir » and its subject
     * (« j'ai », « ça n'a pas », « il l'a », perhaps « pas », « jamais »… between): the past participle, its accent
     * put back (« lancé », « marché »), or null. Only a participle that is a word, of a verb whose present [word]
     * really is; never after « il y a », nor without a subject before « a » (« à »), nor the nouns said after
     * « avoir » ([NOT_PARTICIPLE]: « j'ai envie »).
     */
    private fun participleAfterAux(text: String, word: String, speller: Speller, grammar: Grammar): String? {
        if (!text.endsWith(word) || word.length < 3 || word.any { !it.isLetter() }) return null
        val lower = norm(word)
        if (!lower.endsWith("e") || Speller.fold(lower) in NOT_PARTICIPLE) return null
        val participle = lower.dropLast(1) + "é"
        if (!speller.isWord(participle) || !grammar.isInfinitive(lower.dropLast(1) + "er")) return null
        if (!grammar.agrees(lower, "1s") && !grammar.agrees(lower, "3s")) return null
        val words = Grammar.tokens(text.dropLast(word.length))
        var i = words.size - 1
        var adverbs = 0
        while (i >= 0 && words[i] in AUX_ADVERB && adverbs < 2) { i--; adverbs++ }
        if (i < 1 || words[i] !in AVOIR) return null
        var j = i - 1
        // « ne » as « n' » with the apostrophe missed and « n » touched one key away (« ça k a pas »): a lone letter beside n.
        while (j >= 0 && (words[j] in AUX_CLITIC || (words[j].length == 1 && Speller.besideKey(words[j][0], 'n')))) j--
        if (j < 0 || words[j] !in AUX_SUBJECT) return null
        return shapedAs(participle, word)
    }

    /** What « à tout à l'heure » is said after, its « a » then always « à » (« Bisous a tout à l'heure »). */
    private val SIGN_OFF = setOf(
        "bisous", "bisou", "bises", "bise", "merci", "salut", "allez", "ok", "okay", "bon", "bonne", "bref", "ciao", "bye",
        "voilà", "voila", "alors", "super", "parfait", "génial", "cool", "top", "ouais", "oui", "non", "d'accord", "biz",
    )

    /**
     * [text] ends with « a tout à l'heure » (the second « a » already made « à »): the first is « à » too when it opens
     * the sentence or follows a word one says goodbye with ([SIGN_OFF]: « Bisous a tout à l'heure »). After anything
     * else (« il a tout à l'heure… ») it is left. The text rewritten, or null.
     */
    private fun aBeforeTout(text: String): String? {
        val ws = lastWords(text, 4) ?: return null
        if (norm(ws[0].second) != "a" || norm(ws[1].second) != "tout" || norm(ws[2].second) != "à" || norm(ws[3].second) != "l'heure") return null
        val at = ws[0].first
        val head = text.substring(0, at)
        // The word before (« Bisous », « Bisous, »): a comma alone between them is no other sentence here.
        val upTo = head.trimEnd().removeSuffix(",").trimEnd()
        val prev = norm(upTo.takeLastWhile { it.isLetter() || it == '\'' || it == '’' })
        val opens = head.isBlank() || head.trimEnd().lastOrNull()?.let { it in SENTENCE } == true
        if (!opens && prev !in SIGN_OFF) return null
        return head + grave(text[at]) + text.substring(at + 1)
    }

    /** Letters after which a « q » is the shift (just below it) touched: no word goes on with them (not u, a vowel, w, q). */
    private const val AFTER_SHIFT_Q = "bcdfghjklmnprstvxzyç"

    /** How low on « q » (in key heights below its middle) a touch must land to be read as the shift just below. */
    const val Q_LOW = 0.15f

    /**
     * ⇧ is just below « q »: aiming at it, a thumb lands on the bottom of « q », and a capital comes out as « q » then
     * the small letter (« qyoutube », « qlumo », mid-word « patotqtube »). At [word]'s end (just typed, [taps] its touches),
     * such a « q »: dropped, the next letter in capital (« Youtube », « Lumo », « PatotTube »). Only when sure:
     *  - its touch is known and low on the key ([Q_LOW]); a « q » touched in its middle or higher stays;
     *  - the letter after it is one no word has after « q » ([AFTER_SHIFT_Q]: never qu, qa, qi, qo, q', qw, qq);
     *  - at least three letters follow it before another « q », a vowel among them (« qcm », « qdm », « qlq » stay);
     *  - [word] is not a word, nor one of hers, and no word starts as it does ([speller], [learned]).
     * The word rewritten, or null.
     */
    fun shiftForQ(word: String, taps: TouchTrail.Taps?, speller: Speller?, learned: Learned?): String? {
        if (word.length < 4 || taps == null || speller == null || !taps.matches(word.lowercase())) return null
        if (word.any { !it.isLetter() } || speller.isWord(word) || learned?.knows(word) == true) return null
        val out = StringBuilder(word.length)
        var changed = false
        var i = 0
        while (i < word.length) {
            val c = word[i]
            val next = word.getOrNull(i + 1)
            if ((c == 'q' || c == 'Q') && next != null && next.lowercaseChar() in AFTER_SHIFT_Q) {
                val segment = word.substring(i + 1).takeWhile { it != 'q' && it != 'Q' }
                val low = (taps.dy(i) ?: 0f) >= Q_LOW
                val sounds = segment.length >= 3 && segment.any { Speller.fold(it.lowercaseChar().toString()).firstOrNull()?.let { v -> v in "aeiouy" } == true }
                val start = word.substring(0, i + 2).lowercase()
                val noWord = !speller.startsAWord(start) && learned?.starts(start) != true
                if (low && sounds && noWord) {
                    // Only the « q » goes: every other letter typed stays (« patotqtube » → PatotTube).
                    out.append(next.uppercaseChar())
                    i += 2
                    changed = true
                    continue
                }
            }
            out.append(c)
            i++
        }
        return if (changed) out.toString() else null
    }

    private fun grave(a: Char) = if (a.isUpperCase()) 'À' else 'à'

    /** The letters and apostrophes at the end of [s] (« l'heure », « jusqu'a »). */
    private fun token(s: String) = s.takeLastWhile(::isWordChar).trimStart('\'', '’')

    private fun isWordChar(c: Char) = c.isLetter() || c == '\'' || c == '’'

    private fun norm(s: String) = s.lowercase().replace('’', '\'')

    /**
     * The run of letters and apostrophes just before the cursor when it is words glued by an apostrophe
     * touched for the space (« on'mange », « scroll'et »), [word] being only its end (as [lastWord] reads it); else null.
     */
    fun apostropheGlued(before: CharSequence, word: String, speller: Speller?, learned: Learned?): String? {
        val s = speller ?: return null
        val run = before.toString().takeLastWhile { it.isLetter() || it == '\'' || it == '’' || it == '-' }.trimStart('\'', '’', '-')
        if (run == word || !run.endsWith(word) || run.none { it == '\'' || it == '’' }) return null
        if (learned?.knows(run) == true) return null
        return run.takeIf { s.glued(it, learned) != null }
    }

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
        // « des quznjensuisnsoeti » → « dès que je suis sorti »: « des » before « que » is « dès », in the same change.
        if (before != null) {
            val f = norm(fixed)
            if (f == "que" || f.startsWith("que ") || (f.startsWith("qu'") && f.length > 3)) {
                val b = before.toString()
                val t = b.trimEnd()
                val gap = b.substring(t.length)
                val des = t.takeLastWhile { it.isLetter() }
                val pre = t.dropLast(des.length).lastOrNull()
                if (gap.isNotEmpty() && '\n' !in gap && norm(des) == "des" && (pre == null || pre.isWhitespace() || pre in "(«\"“")) {
                    return "$des$gap$typed" to des[0] + (if (des[1].isUpperCase()) "ÈS" else "ès") + gap + fixed
                }
            }
        }
        val lone = before?.let { loneElision(it) } ?: return typed to fixed
        if (!Speller.startsVowel(fixed)) return typed to fixed
        // Not « j a » (nothing French), as at the space (Corrector).
        if (lone.lowercase() in setOf("c", "d", "j", "s") && norm(fixed) in setOf("a", "à")) return typed to fixed
        return "$lone $typed" to "$lone'$fixed"
    }
}
