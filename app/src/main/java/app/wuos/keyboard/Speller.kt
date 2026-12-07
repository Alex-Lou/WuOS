package app.wuos.keyboard

import java.io.BufferedReader
import java.text.Normalizer

/**
 * The French words of the keyboard (Lexique 3.83, lexique.org, CC BY-SA 4.0:
 * 125 000 words, each with how often it is used, 0 to 20), on the phone,
 * nothing sent. Says whether a word exists, puts back the accents of a word
 * that has only one way to be written, and finds the word meant when one or
 * two letters are wrong, to PROPOSE it (never written without a tap).
 * Without Android: tested on its own (SpellerTest).
 */
class Speller private constructor(private val words: Array<String>, private val freq: ByteArray) {

    /** Without accents → the words written with them (« etre » → être). */
    private val folded: Map<String, IntArray> = buildMap<String, MutableList<Int>> {
        words.forEachIndexed { i, w -> val f = fold(w); if (f != w) getOrPut(f) { mutableListOf() }.add(i) }
    }.mapValues { it.value.toIntArray() }

    private fun index(w: String) = words.binarySearch(w)

    /**
     * The plain forms of the accented words (the keys of [folded], no new strings), sorted, each with
     * its most used word's frequency: a word typed without its accents (« ecri » for écrire) can still be
     * seen going on ([goesOn]), at each touch, without a second copy of the whole list.
     */
    private val foldedKeys: Array<String> = folded.keys.sorted().toTypedArray()
    private val foldedFreq: ByteArray = ByteArray(foldedKeys.size) { k -> folded.getValue(foldedKeys[k]).maxOf { freq[it] } }

    /** How often the word is used (0 to 20), or -1 if it is not a word. */
    fun frequency(word: String): Int = index(norm(word)).let { if (it >= 0) freq[it].toInt() else -1 }

    fun isWord(word: String) = frequency(word) >= 0

    /**
     * How likely a word goes on as [start]: the frequency (0 to 20) of the most used word starting so,
     * -1 if none does. Looks at a few hundred words at most (it runs at each touch).
     */
    fun prefixWeight(start: String): Int {
        val s = norm(start)
        if (s.isEmpty()) return -1
        val i = index(s)
        var at = if (i >= 0) i else -i - 1
        var best = -1
        var seen = 0
        while (at < words.size && seen < 400 && words[at].startsWith(s)) {
            if (freq[at] > best) best = freq[at].toInt()
            if (best >= 20) break
            at++; seen++
        }
        return best
    }

    /**
     * Like [prefixWeight], but accents not needed: « ecri » goes on (écrire), as most people type without
     * them. And a letter that loses its vowel then an apostrophe (« l' », « qu' », « jusqu' ») always
     * goes on. Used to decide whether a key just above the space bar was meant as a space ([Keys.spaceRather]).
     */
    fun goesOn(start: String): Int {
        val s = norm(start)
        if (s.isEmpty()) return -1
        if (s.last() == '\'' && s.dropLast(1) in ELIDED) return 20
        var best = prefixWeight(s)
        val f = fold(s)
        val i = foldedKeys.binarySearch(f)
        var at = if (i >= 0) i else -i - 1
        var seen = 0
        while (at < foldedKeys.size && seen < 400 && foldedKeys[at].startsWith(f)) {
            if (foldedFreq[at] > best) best = foldedFreq[at].toInt()
            if (best >= 20) break
            at++; seen++
        }
        return best
    }

    /**
     * How common [word] is as a finished word (0 to 20), -1 if it is not one: a word of the list, or one
     * the keyboard would finish itself at the space (the hand list's « jai » → j'ai, « ecris » → écris,
     * whose accents have only one way). One letter alone only when common (a, à, y): « j » or « n » are
     * in the list, but a word of one letter that rare is almost always the start of a longer one.
     */
    fun complete(word: String): Int {
        if (!plain(word)) return -1
        val f = frequency(word).takeIf { it >= 0 }
            ?: Corrector.hand(word)?.let { frequency(it).coerceAtLeast(10) }
            ?: accents(word)?.let { frequency(it) }
            ?: return -1
        return if (word.length == 1 && f < ONE_LETTER) -1 else f
    }

    /** Some word starts with [start]: it may still be being typed. */
    fun startsAWord(start: String): Boolean {
        val s = norm(start)
        val i = index(s)
        if (i >= 0) return true
        val at = -i - 1
        return at < words.size && words[at].startsWith(s)
    }

    /**
     * [typed] is not a word, and written with accents it is one, only one:
     * that one (« deja » → déjà, « etait » → était). Null if it is a word, or
     * if the accents could make several (then [propose] offers the likeliest).
     */
    fun accents(typed: String): String? {
        if (!plain(typed) || isWord(typed)) return null
        val all = folded[fold(norm(typed))] ?: return null
        return if (all.size == 1) shaped(words[all[0]], typed) else null
    }

    /**
     * The word most likely meant by [typed] (not a word): its accents, one or
     * two letters wrong, missing, doubled or swapped, or a key next to the
     * space bar touched instead of a space (« quenje » → que je). Null if
     * nothing is likely enough.
     */
    fun propose(typed: String, prev: String? = null, learned: Learned? = null, taps: TouchTrail.Taps? = null, alive: () -> Boolean = { true }): String? =
        proposals(typed, prev, learned, 1, taps, alive).firstOrNull()

    /**
     * The [most] likeliest words meant by [typed] (not a word), best first ([propose] gives the first).
     * [taps]: where the finger landed for each of its letters, when known ([TouchTrail]): a slip to a key
     * then costs what the touch says ([TouchTrail.Taps.cost]), not a flat price. Null: as before.
     */
    fun proposals(typed: String, prev: String? = null, learned: Learned? = null, most: Int = 3, taps: TouchTrail.Taps? = null, alive: () -> Boolean = { true }): List<String> =
        scored(typed, prev, learned, alive, taps).entries.filter { it.value >= MIN_SCORE }.sortedByDescending { it.value }.take(most).map { shaped(it.key, typed) }

    /**
     * The one word [typed] surely meant, to write it at once (a plain slip:
     * « jje » → je): far likelier than anything else, else null (then only proposed).
     */
    fun sure(typed: String, prev: String? = null, learned: Learned? = null, taps: TouchTrail.Taps? = null, alive: () -> Boolean = { true }): String? =
        sureOf(scored(typed, prev, learned, alive, taps).entries.sortedByDescending { it.value }, typed, elides(prev), tapsOf(typed, taps))

    /** At a word's end: the word surely meant (written at once), else up to [most] proposals; the search done once for both. */
    fun guess(typed: String, prev: String? = null, learned: Learned? = null, most: Int = 3, taps: TouchTrail.Taps? = null, alive: () -> Boolean = { true }): Pair<String?, List<String>> =
        guessed(typed, prev, learned, most, taps, alive).let { Pair(it.sure, it.proposals) }

    /**
     * What [guess] finds, with [margin]: how far the sure word is ahead of the next one
     * (its score less the runner-up's). Needed to decide whether a word already left
     * behind may still be rewritten while the next one is typed ([mayFixBehind]).
     */
    class Guess(val sure: String?, val proposals: List<String>, val margin: Double)

    fun guessed(typed: String, prev: String? = null, learned: Learned? = null, most: Int = 3, taps: TouchTrail.Taps? = null, alive: () -> Boolean = { true }): Guess {
        val ranked = scored(typed, prev, learned, alive, taps).entries.sortedByDescending { it.value }
        val sure = sureOf(ranked, typed, elides(prev), tapsOf(typed, taps))
        val margin = (ranked.firstOrNull()?.value ?: 0.0) - (ranked.getOrNull(1)?.value ?: 0.0)
        if (sure != null) return Guess(sure, emptyList(), margin)
        // Two (or three) words glued by a key just above the space bar: written at once when clearly
        // the best reading (see [splitOf]); the gap kept is the one over the best single word.
        splitOf(ranked, typed, learned)?.let { (split, gap) -> return Guess(split, emptyList(), gap) }
        return Guess(null, ranked.filter { it.value >= MIN_SCORE }.take(most).map { shaped(it.key, typed) }, margin)
    }

    /**
     * The glued words [glued] finds in [typed], when sure enough to be written without asking: common
     * words (score at least [SPLIT_SURE]), still the best reading once the word before had its say
     * (first of [ranked]), and well ahead ([SPLIT_GAP]) of the best single word the letters could
     * also be (« sion »: son, not « si on »). With that gap, or null.
     */
    private fun splitOf(ranked: List<Map.Entry<String, Double>>, typed: String, learned: Learned?): Pair<String, Double>? {
        val top = ranked.firstOrNull() ?: return null
        // The reading found as it was ranked: without, or with, a two-letter word put right ([shortBesideSlip]).
        val (split, score) = listOfNotNull(glued(typed, learned), glued(typed, learned, short = true))
            .firstOrNull { it.first == top.key } ?: return null
        if (score < SPLIT_SURE) return null
        // No single word at all: the gap is the split's whole score.
        val gap = top.value - (ranked.firstOrNull { ' ' !in it.key }?.value ?: 0.0)
        if (gap < SPLIT_GAP) return null
        return shaped(split, typed) to gap
    }

    /**
     * [typed] (not a word, nor one of hers) read as words glued together, as a fast typist's thumb
     * leaves them: one of the keys just above the space bar (n, b, v, the apostrophe) touched instead
     * of the space (« bienndes » → bien des, « on'mange » → on mange), the space missed altogether
     * (« jesuis » → je suis), « n » meant as « n' » after a subject (« ilny » → il n'y), up to four
     * words (« ilnyben » → il n'y en, « quznjensuisnsoeti » → que je suis sorti), or such a key at the
     * very end (« rentrern » → rentrer: then a single word, its cost low, in [scored]). Each part must be
     * a word of the list, put back with its accents (« ecris » → écris), the hand list's (« jai » → j'ai),
     * or one of hers; a part of three letters or more cut off by such a key may also have one letter on the
     * key right beside (« quz » → que, « soeti » → sorti), at a cost. The best reading and its score: the
     * least common part's frequency less what the changes cost. Null if none.
     */
    fun glued(typed: String, learned: Learned? = null, short: Boolean = false): Pair<String, Double>? {
        if (!plain(typed) || typed.length < 3) return null
        val w = norm(typed)
        if (isWord(w) || learned?.knows(w) == true || Corrector.hand(w) != null) return null
        return gluedParts(w, learned, 4, short)
    }

    /**
     * A part of a glued run as a word ([glued]): the word written and its score, or null. [slip]: when it
     * is not a word as typed, one letter on the key right beside may be put right (only for three letters
     * or more: two letters with a slip could be too many words), for [GLUED_SLIP_COST]. [short]: two letters too,
     * as the last of two words after one typed exactly, and only for a clearly commonest word ([shortBesideSlip]).
     */
    private fun part(x: String, learned: Learned?, slip: Boolean = false, short: Boolean = false): Pair<String, Double>? {
        // A part starts and ends with a letter: « l' » alone is half of « l'heure », never a word of its own here.
        if (x.isEmpty() || !x.first().isLetter() || !x.last().isLetter()) return null
        val f = frequency(x)
        val found = when {
            f >= 0 -> x to f.toDouble()
            else -> Corrector.hand(x)?.let { it to frequency(it).coerceAtLeast(10) - 0.5 }
                ?: accents(x)?.let { it to frequency(it) - 0.5 }
                ?: learned?.form(x)?.let { it to LEARNED_FREQ }
                ?: (if (slip) besideSlip(x, short) else null)
        } ?: return null
        // One letter alone: only the common ones (a, à, y); two letters: not the list's rarities (« da »).
        val least = when (x.length) { 1 -> ONE_LETTER.toDouble(); 2 -> 10.0; else -> 6.0 }
        return found.takeIf { it.second >= least }
    }

    /**
     * [x] (three letters or more, not a word) with one letter changed for the key right beside it, as the
     * part of a glued run ([part]): the most common such word and its score (its frequency less
     * [GLUED_SLIP_COST]), or null. Only the key beside: a letter far away, missing or too many is not tried.
     */
    private fun besideSlip(x: String, short: Boolean = false): Pair<String, Double>? {
        if (x.length == 2) return if (short) shortBesideSlip(x) else null
        if (x.length < 3) return null
        var found: Pair<String, Double>? = null
        for (i in x.indices) {
            for (c in neighbours(x[i])) {
                val y = x.substring(0, i) + c + x.substring(i + 1)
                val f = frequency(y)
                if (f >= 0 && f - GLUED_SLIP_COST > (found?.second ?: Double.NEGATIVE_INFINITY)) found = y to f - GLUED_SLIP_COST
            }
        }
        return found
    }

    /**
     * [x] (two letters, not a word) with one letter changed for a key touching it straight on (same row, or the row
     * just above or below, not a corner: « zu » → au, z beside a), as the part of a glued run (« tapenzu » → tape au).
     * Two letters reach many words that way, so only a common word, and only when it is clearly the commonest of
     * those reached (« au » 19, then « eu » 16): else null. Its score is its frequency less [GLUED_SHORT_SLIP_COST].
     */
    private fun shortBesideSlip(x: String): Pair<String, Double>? {
        val found = ArrayList<Pair<String, Int>>()
        for (i in x.indices) for (c in neighbours(x[i])) {
            if (!straightBeside(x[i], c)) continue
            val y = x.substring(0, i) + c + x.substring(i + 1)
            val f = frequency(y)
            if (f >= 0) found += y to f
        }
        val ranked = found.sortedByDescending { it.second }
        val best = ranked.firstOrNull() ?: return null
        if (best.second < SHORT_SLIP_FREQ) return null
        val next = ranked.getOrNull(1)?.second ?: -1
        if (best.second - next < SHORT_SLIP_AHEAD) return null
        return best.first to best.second - GLUED_SHORT_SLIP_COST
    }

    /** [w] as up to [most] words glued (see [glued]): the best reading and its score. */
    private fun gluedParts(w: String, learned: Learned?, most: Int, short: Boolean = false): Pair<String, Double>? {
        if (most < 2) return null
        var best: Pair<String, Double>? = null
        fun offer(text: String, score: Double) { if (score > (best?.second ?: Double.NEGATIVE_INFINITY)) best = text to score }
        // The rest is a word, or (one more time) words glued themselves.
        fun rest(b: String, twoLetters: Boolean = false): Pair<String, Double>? {
            val whole = part(b, learned, slip = true, short = twoLetters)
            val more = gluedParts(b, learned, most - 1)
            return if (more != null && (whole == null || more.second > whole.second)) more else whole
        }
        for (i in 1 until w.length - 1) {
            val c = w[i]
            if (c !in GLUE) continue
            val head = w.substring(0, i)
            // An apostrophe after « l », « qu », « jusqu »…: a real elision (l'heure), never a space.
            if (c == '\'' && head in ELIDED) continue
            val b = w.substring(i + 1)
            val known = part(head, learned, slip = true)
            if (known == null) {
                // « scroll'et »: a word the list does not have (a name, an English word), then an apostrophe that no
                // French word takes after it, then a common word: the apostrophe was the space. The first word is kept
                // as typed; only the common word after it counts.
                if (c != '\'' || head.length < 3 || !head.all { it.isLetter() }) continue
                rest(b)?.let { (rb, sb) -> if (sb >= COMMON_AFTER_UNKNOWN) offer("$head $rb", sb - GLUE_COST) }
                continue
            }
            val (a, sa) = known
            // « lencorrecteur » → le correcteur: after a determiner, a noun of its own (five letters or more, as typed)
            // is what comes, rare or not; unless the letters also read as « l'en… » (« lenvoie »: l'envoie).
            val det = a in DETERMINERS && b.length >= 5 && frequency(b) >= 0 && !(a.length == 2 && (isWord(w.substring(1)) || accents(w.substring(1)) != null))
            // Two letters with a key beside (« tapenzu » → tape au) only as the last of two words, the first one typed
            // exactly as it is: else « oensss » would read « le ses » (a slip in each), not penses.
            val exact = short && part(head, learned) != null
            rest(b, twoLetters = exact)?.let { (rb, sb) -> offer("$a $rb", minOf(sa, if (det && rb == b) sb + DETERMINER_HELP else sb) - GLUE_COST) }
            // « il ny » is « il n'y »: the « n » was meant, the space and apostrophe forgotten (after a subject only:
            // « mercina » is not « merci n'a »). Keeping every letter typed, a little likelier than a space.
            if (c == 'n' && a in SUBJECTS && b.first() in "aeiouyhàâéèêîôû") {
                rest(b)?.let { (rb, sb) -> offer("$a n'$rb", minOf(sa, sb) - ELISION_COST) }
            }
        }
        // No key at all for the space: only common words (any two rarer ones can be found in a long word).
        for (i in 2..w.length - 2) {
            val (a, sa) = part(w.substring(0, i), learned) ?: continue
            val (b, sb) = part(w.substring(i), learned) ?: continue
            if (minOf(sa, sb) >= 12) offer("$a $b", minOf(sa, sb) - MISSED_COST)
        }
        return best
    }

    /**
     * The word just ended, [typed], has a sure correction [fixed], but [ahead] letters of the
     * next word were typed while it was looked for. Rewriting a word behind the finger is what
     * makes « words appear » for a fast typist, so from two letters ahead only a near-certain
     * fix goes through: the same letters with their accents put back, or, on a word of four
     * letters or more, a single letter that was the key right beside, the fix far ahead of any
     * other ([margin]). A real word, or one this person uses, is never rewritten at all.
     * [prev]: the word before; when [fixed] is known to follow it (« tu peux »), a little less far ahead will do
     * ([BEHIND_PAIR_GAP]): « Tu oeux » then « pa… » is still « Tu peux ».
     */
    fun mayFixBehind(typed: String, fixed: String, ahead: Int, margin: Double, learned: Learned? = null, prev: String? = null): Boolean {
        if (isWord(typed) || learned?.knows(typed) == true) return false
        if (ahead <= 1) return true
        val w = norm(typed)
        val c = norm(fixed)
        if (fold(w) == fold(c)) return true
        // Three words or more glued by keys above the space bar (« quznjensuisnsoeti » → que je suis sorti), with no
        // single word anywhere near: the run as typed means nothing, so it is put apart even once the next word is
        // started. (Two words, « bienndes », still wait: a single word of hers is likelier there.)
        if (c.count { it == ' ' } >= 2 && margin >= BEHIND_GAP) return true
        val paired = prev != null && learned != null && learned.follows(prev, c) > 0
        if (w.length < 4 || w.length != c.length || margin < if (paired) BEHIND_PAIR_GAP else BEHIND_GAP) return false
        val diff = w.indices.filter { w[it] != c[it] }
        if (diff.size != 1) return false
        val i = diff[0]
        val base = fold(c[i].toString()).firstOrNull() ?: return false
        return base in neighbours(w[i])
    }

    /**
     * [elided]: the word comes just after a letter that lost its vowel (« t' », or « t » and a space): only a
     * word starting with a vowel can be meant there, which makes the one left a little surer ([ELISION_HELP]).
     */
    private fun sureOf(ranked: List<Map.Entry<String, Double>>, typed: String, elided: Boolean = false, taps: TouchTrail.Taps? = null): String? {
        val first = ranked.firstOrNull() ?: return null
        val second = ranked.getOrNull(1)?.value ?: Double.NEGATIVE_INFINITY
        twoKeysBeside(ranked, norm(typed), taps)?.let { return shaped(it, typed) }
        if (' ' in first.key || first.value - second < SURE_GAP) return null
        // Only one small slip: a key beside, two letters swapped, one too many.
        // (« tst », « jsuis », « oki » may be meant as they are: only proposed.)
        val w = norm(typed)
        val c = first.key
        // The first letter is where a word is most often meant as typed: changed only by the key right beside it.
        if (fold(c).firstOrNull() != fold(w).firstOrNull() && !firstKeySlip(w, c, taps)) return null
        if (w.length < 4 && c.length == w.length) return null // « oki », « pk »: too short to be sure of a key beside
        val slip = edits(w, all = false, taps = taps).filter { it.first == c }.minOfOrNull { it.second }
            ?: (if (c in repeatedSlips(w)) REPEATED_COST else null) ?: return null
        if (slip > 2.5) return null
        // A long word (« mninuit », seven letters) with one small slip is far less often meant as typed than a
        // short one: a less common word will do there (« minuit », 12), still well ahead of the next.
        val sure = if (w.length >= LONG_WORD) SURE_LONG else SURE
        // Written without asking: a word of the dictionary only. One of the person's own (learned) is offered,
        // never written by itself (a slip learned by mistake would then come back on its own).
        val f = frequency(c)
        if (f < 0) return null
        // Nothing else near at all (« textz »: only texte; « progrzsszr »: only progresser), the same length, keys
        // beside only: a word less common will do, the letters typed meaning nothing else.
        val alone = second < MIN_SCORE && w.length >= 5 && c.length == w.length && slip <= REPEATED_COST && f >= ALONE_FREQ
        if (alone) return shaped(c, typed)
        if (first.value < sure) return null
        // The word before ([Learned.follows]) may tip a close call, never make a rarer word sure on its own.
        // After « t' » it may tip a little more: there, only a word starting with a vowel can come at all.
        if (f - slip < sure - if (elided) ELISION_HELP else PAIR_HELP) return null
        return shaped(c, typed)
    }

    /**
     * A long word (seven letters or more, [LONG_WORD]) with two of its letters each on the key right beside the one
     * meant, every other letter in its place (« zffoets » → efforts: z for e, e for r). So many letters in place mean
     * little else: written at once when that word is the best found ([ranked]'s first), common enough ([ALONE_FREQ]),
     * and no other word of that length comes near it ([SURE_GAP]). A word that only lines up once a letter is dropped
     * (« effets ») does not stand against it. Else null.
     */
    private fun twoKeysBeside(ranked: List<Map.Entry<String, Double>>, w: String, taps: TouchTrail.Taps? = null): String? {
        if (w.length < LONG_WORD) return null
        val first = ranked.firstOrNull() ?: return null
        val c = first.key
        if (' ' in c || c.length != w.length || frequency(c) < ALONE_FREQ) return null
        val fw = fold(w)
        val fc = fold(c)
        if (fw.length != fc.length) return null
        val diff = fw.indices.filter { fw[it] != fc[it] }
        if (diff.size != 2 || diff.any { fc[it] !in neighbours(fw[it]) }) return null
        // Where the finger landed is known: neither letter was typed dead in the middle of its own key.
        if (taps != null && diff.any { (taps.cost(it, fc[it]) ?: 0.0) > TOUCH_SURE_SLIP }) return null
        if (ranked.drop(1).any { it.key.length == c.length && first.value - it.value < SURE_GAP }) return null
        return c
    }

    /**
     * [c] is [w] with only its first letter changed for the key right beside it on AZERTY (its accents put back
     * anywhere): « zcris » → écris, the thumb landing on z for e. Only on a word of four letters or more, for a
     * common word: a short or rare one is too easily meant as typed (« zut »). Whether [w] is a word or one of
     * hers was asked before ([scored] finds nothing for those), and how far ahead [c] is too ([sureOf]).
     */
    private fun firstKeySlip(w: String, c: String, taps: TouchTrail.Taps? = null): Boolean {
        if (w.length < 4 || c.length != w.length || frequency(c) < FIRST_KEY_COMMON) return false
        val fw = fold(w)
        val fc = fold(c)
        if (fw.length != fc.length || fw.drop(1) != fc.drop(1)) return false
        // Where the finger landed is known: not a first letter typed dead in the middle of its own key.
        if (taps != null && (taps.cost(0, fc[0]) ?: 0.0) > TOUCH_SURE_SLIP) return false
        return fc[0] in neighbours(fw[0])
    }

    /** [taps] when they are those of [typed] (one per letter, the same keys), else null: the old costs then. */
    private fun tapsOf(typed: String, taps: TouchTrail.Taps?): TouchTrail.Taps? = taps?.takeIf { it.matches(norm(typed)) }

    /** [prev] is a letter that loses its vowel (« t' », « qu' », or « t » alone before a space meant as the apostrophe). */
    private fun elides(prev: String?): Boolean = prev != null && norm(prev).trimEnd('\'') in ELIDED

    /**
     * [typed] (not a word) could take its accents in several ways (« pates »: pâtes, pâtés), and the word
     * before chooses one: the only one of them this person (or the few pairs known from the start, « des
     * pâtes ») puts after [prev]. Null when none, or more than one, follows it: then left to the proposals.
     */
    fun accentsAfter(typed: String, prev: String?, learned: Learned?): String? {
        if (prev == null || learned == null || !plain(typed) || isWord(typed)) return null
        val all = folded[fold(norm(typed))] ?: return null
        if (all.size < 2) return null
        val liked = all.map { words[it] }.filter { learned.follows(prev, it) > 0 }
        return liked.singleOrNull()?.let { shaped(it, typed) }
    }

    /** Each word [typed] may have meant, with how likely (its frequency, less the cost of the slips). */
    private fun scored(typed: String, prev: String?, learned: Learned?, alive: () -> Boolean, touches: TouchTrail.Taps? = null): Map<String, Double> {
        if (!plain(typed) || typed.length < 2 || isWord(typed) || learned?.knows(typed) == true) return emptyMap()
        val w = norm(typed)
        // Where the finger landed for each letter, only when they are this word's own touches.
        val taps = tapsOf(typed, touches)
        val best = HashMap<String, Double>()
        fun offer(candidate: String, cost: Double) {
            val f = frequency(candidate)
            if (f < 0) {
                // Not a word: maybe one of the hand list (« ca » → ça), or one the person uses (« android »).
                Corrector.hand(candidate)?.let { return offer(it, cost + 0.5) }
                learned?.form(candidate)?.let { best.merge(it, LEARNED_FREQ - cost, ::maxOf) }
                return
            }
            val score = f - cost
            if (score > (best[candidate] ?: Double.NEGATIVE_INFINITY)) best[candidate] = score
        }
        folded[fold(w)]?.forEach { offer(words[it], 0.5) }
        val near = edits(w, taps = taps)
        near.forEach { (c, cost) -> offer(c, cost) }
        // The same key beside hit each time for one letter (« progrzsszr »: z for e, twice): one slip, not two.
        for (c in repeatedSlips(w)) offer(c, REPEATED_COST)
        // Two words glued: a key near the space bar instead of the space, or no space at all.
        for (i in 1 until w.length - 1) {
            val b = w.substring(i + 1)
            if (w[i] in NEAR_SPACE && b.isNotEmpty()) pair(w.substring(0, i), b)?.let { best.merge(it.first, it.second - 2.0, ::maxOf) }
            pair(w.substring(0, i), w.substring(i))?.let { (s, f) -> if (f >= 12) best.merge(s, f - 3.0, ::maxOf) }
        }
        // Words glued by a key above the space bar, read whole (accents put back, « n' », three words): see [glued].
        glued(typed, learned)?.let { (g, score) -> best.merge(g, score, ::maxOf) }
        // A key above the space bar at the very end (« rentrern? »): the space before the mark, missed. Cheaper than
        // any other letter too many (« rentrer » rather than « rentrera »); a word or one of hers, never a single letter
        // too rare.
        if (w.length >= 2 && w.last() in GLUE && w.last() != '\'') {
            val cut = w.dropLast(1)
            if (frequency(cut) >= 0 && (cut.length > 1 || frequency(cut) >= ONE_LETTER)) offer(cut, GLUE_COST)
        }
        if (!alive()) return emptyMap()
        // The costlier searches only when nothing good is found yet (they are many times dearer):
        // glued words with their own slips (« jaindepuso » → j'ai depuis), one slip each, then two.
        fun glued(deep: Boolean) {
            for (i in 2 until w.length - 2) {
                if (!alive()) return
                if (w[i] in NEAR_SPACE) fixedPair(w.substring(0, i), w.substring(i + 1), deep, alive)?.let { best.merge(it.first, it.second - 3.0, ::maxOf) }
            }
        }
        if ((best.values.maxOrNull() ?: 0.0) < GOOD) glued(deep = false)
        if (!alive()) return emptyMap()
        // Nothing one letter away: two letters (common words only), and glued words with two slips.
        // Glued words with two slips on one side first: far cheaper than two in a long word.
        if (best.isEmpty() && w.length >= 5) glued(deep = true)
        if (best.isEmpty() && w.length >= 5) {
            for ((c, cost) in near) {
                if (!alive()) return emptyMap()
                // A second key changed in a word of the same length: its letters are still where they were touched.
                for ((c2, cost2) in edits(c, all = false, taps = if (c.length == w.length) taps else null)) {
                    val f = frequency(c2)
                    if (f >= 8) best.merge(c2, f - cost - cost2, ::maxOf)
                }
            }
        }
        if (!alive()) return emptyMap()
        // Last, two words glued with the last one of two letters on a key beside (« tapenzu » → tape au): only when
        // well ahead ([SPLIT_GAP]) of every single word found, so it never pushes back a word one slip away
        // (« contenrs »: contents, not « conte es »), nor stops the searches above.
        glued(typed, learned, short = true)?.let { (g, score) ->
            val single = best.filterKeys { ' ' !in it }.values.maxOrNull() ?: 0.0
            if (score - single >= SPLIT_GAP) best.merge(g, score, ::maxOf)
        }
        // The word before: « comme cz » → ça rather than ce. Not for a word the letters reach only by a key
        // far away (or two slips): « tu oeux » is peux (o beside p), never veux (v far from o), however often
        // « tu veux » was typed before; the habit of the pair must not outweigh where the finger landed.
        if (prev != null && learned != null) best.replaceAll { c, score ->
            val n = learned.follows(prev, c.substringBefore(' '))
            val f = if (' ' in c) -1 else frequency(c)
            val far = f >= 0 && f - score >= FAR_SLIP
            if (n > 0 && !far) score + minOf(2 + n, 6) else score
        }
        // Just after « t' » (or « t » then a space for it): only a word starting with a vowel or an h can be
        // meant (« t zcris » is t'écris, never t'cris), the others go, and those left are a little likelier.
        if (elides(prev)) {
            best.keys.removeAll { !startsVowel(it) }
            best.replaceAll { _, score -> score + ELISION_HELP }
        }
        return best
    }

    /**
     * [w] with every one of a letter that comes twice or more changed for the same key beside it (« progrzsszr »:
     * each z for e → progresser): the words it makes, accents put back. A finger landing beside the same key each time.
     */
    private fun repeatedSlips(w: String): List<String> {
        val out = ArrayList<String>()
        for (ch in w.toSet()) {
            if (w.count { it == ch } < 2) continue
            for (n in neighbours(ch)) {
                val y = w.replace(ch, n)
                if (index(y) >= 0) out += y
                folded[y]?.forEach { out += words[it] }
            }
        }
        return out
    }

    /**
     * [typed] is a word: the same written with other accents, the most used
     * first (« a » → à, « mange » → mangé, « ou » → où). Empty if none.
     */
    fun otherAccents(typed: String): List<String> {
        if (!plain(typed)) return emptyList()
        val w = norm(typed)
        val f = fold(w)
        val all = (folded[f]?.map { words[it] }.orEmpty() + (if (index(f) >= 0) listOf(f) else emptyList())).distinct()
        return all.filter { it != w && frequency(it) >= 3 }.sortedByDescending { frequency(it) }.map { shaped(it, typed) }
    }

    /** Every word written with the letters of [typed], accents or not (« appelle » → appelle; « pates » → pâtes, pâtés). */
    fun spellings(typed: String): List<String> {
        if (!plain(typed)) return emptyList()
        val w = norm(typed)
        return ((if (index(w) >= 0) listOf(w) else emptyList()) + folded[fold(w)]?.map { words[it] }.orEmpty()).distinct()
    }

    /** Two words, each a word or one slip away from one: both, and the lower score. */
    private fun fixedPair(a: String, b: String, deep: Boolean, alive: () -> Boolean): Pair<String, Double>? {
        if (a.length < 2 || b.length < 2) return null
        // One slip each first; two only on one side, the other being fine (far cheaper).
        val ea = piece(a, false, alive)
        val eb = piece(b, false, alive)
        if (ea == null && eb == null) return null
        if (!deep && (ea == null || eb == null)) return null
        val (wa, sa) = ea ?: piece(a, true, alive) ?: return null
        val (wb, sb) = eb ?: piece(b, true, alive) ?: return null
        // Both words needed a slip: the lower score counts only one of them, so the other is paid here.
        // A slip on each side is only tried once nothing else was found ([deep]): « mninuit » is minuit (one letter too
        // many), not « ni nuit » (a letter too many, one missing, and a key for the space).
        val bothSlipped = wa != a && wb != b && frequency(a) < 0 && frequency(b) < 0 && Corrector.hand(a) == null && Corrector.hand(b) == null
        if (bothSlipped && !deep) return null
        return "$wa $wb" to minOf(sa, sb) - if (bothSlipped) BOTH_SLIPPED_COST else 0.0
    }

    /** [x] as a word: itself, the hand list's (« jai » → j'ai), or one slip away. Its score (frequency minus the slip). */
    private fun piece(x: String, deep: Boolean, alive: () -> Boolean): Pair<String, Double>? {
        frequency(x).takeIf { it >= 0 }?.let { return x to it.toDouble() }
        Corrector.hand(x)?.let { h -> return h to frequency(h).coerceAtLeast(10) - 0.5 }
        // Two letters with a slip could be too many common words (« oe » → le, te, oh…): only exact ones.
        if (x.length < 3) return null
        var found: Pair<String, Double>? = null
        val near = edits(x)
        for ((c, cost) in near) {
            // One of two glued words: a key far away is too loose a guess there (« mni » is not « moi »).
            if (cost >= FAR_SLIP) continue
            val f = frequency(c)
            if (f >= 0 && f - cost > (found?.second ?: MIN_SCORE)) found = c to f - cost
        }
        // Nothing one slip away: two ([deep] only, common words, as in [propose]).
        if (deep && found == null && x.length >= 5) for ((c, cost) in near) {
            if (!alive()) return null
            for ((c2, cost2) in edits(c, all = false)) {
                val f = frequency(c2)
                if (f >= 8 && f - cost - cost2 > (found?.second ?: MIN_SCORE)) found = c2 to f - cost - cost2
            }
        }
        return found
    }

    /**
     * [run] is words joined by full stops, the key beside the space bar
     * (« Le.correcteur », « est.le.corrige »): the words with spaces, or null.
     * Not after a full stop that starts a sentence (a capital), nor in a link.
     */
    fun spaces(run: String): String? {
        val parts = run.split('.')
        if (parts.size < 2 || parts.any { !plain(it) }) return null
        if (parts.drop(1).any { it.first().isUpperCase() }) return null
        if (parts.any { !isWord(it) && accents(it) == null }) return null
        return parts.joinToString(" ") { accents(it) ?: it }
    }

    /** Two real words, with the less used one's frequency. */
    private fun pair(a: String, b: String): Pair<String, Int>? {
        val fa = frequency(a)
        val fb = frequency(b)
        if (fa < 0 || fb < 0 || a.length + b.length < 3) return null
        // One letter alone is a word only for a few (à, a, y…): those are common.
        if ((a.length == 1 && fa < 15) || (b.length == 1 && fb < 15)) return null
        return "$a $b" to minOf(fa, fb)
    }

    /**
     * The strings one change away from [w], with what the change costs: a
     * neighbouring key is a small slip, any other letter a bigger one.
     * [all] false: only the common slips (for a second change).
     * [taps]: where each letter of [w] was touched (same positions): a letter changed for another key then
     * costs what that touch says ([TouchTrail.Taps.cost]: cheap from a border, dear from a key's middle).
     */
    private fun edits(w: String, all: Boolean = true, taps: TouchTrail.Taps? = null): List<Pair<String, Double>> {
        val out = ArrayList<Pair<String, Double>>()
        for (i in w.indices) {
            out += (w.removeRange(i, i + 1) to 2.5) // a letter too many
            if (i + 1 < w.length) out += (w.substring(0, i) + w[i + 1] + w[i] + w.substring(i + 2) to 2.0) // two swapped
            // A plain letter is its own base (no Normalizer for it: this runs for each of hundreds of candidates).
            val base = if (w[i].code < 128) w[i] else fold(w[i].toString()).firstOrNull() ?: w[i]
            val around = neighbours(base)
            for ((k, c) in LETTERS.withIndex()) {
                if (c == w[i]) continue
                val near = FOLDED[k] in around
                if (!all && !near) continue
                out += (w.substring(0, i) + c + w.substring(i + 1) to (taps?.cost(i, c) ?: if (near) 2.0 else 4.0))
            }
        }
        if (all) for (i in 0..w.length) for (c in LETTERS) out += (w.substring(0, i) + c + w.substring(i) to 3.0) // a letter missing
        return out
    }

    /** [word] written as [typed] was: a capital first, or all in capitals. */
    private fun shaped(word: String, typed: String): String = when {
        typed.length > 1 && typed.all { !it.isLetter() || it.isUpperCase() } -> word.uppercase()
        typed.first().isUpperCase() -> word.replaceFirstChar { it.uppercase() }
        else -> word
    }

    companion object {
        /** Below this (frequency minus the cost of the changes), nothing is proposed. */
        private const val MIN_SCORE = 4.0

        /** A proposal at least this good: the costlier searches are not needed. */
        private const val GOOD = 12.0

        /** Written at once, without asking: this likely at least, and this far ahead of the next one. */
        private const val SURE = 13.0
        private const val SURE_GAP = 4.0

        /** A typed word this long at least ([sureOf]): written at once from [SURE_LONG], the same gap ahead. */
        private const val LONG_WORD = 7
        private const val SURE_LONG = 9.0

        /** What a slip costs from which the word before no longer lifts a word (a key far away, or two slips). */
        private const val FAR_SLIP = 4.0

        /** Two words glued with a slip in each ([fixedPair]): what the second slip costs. */
        private const val BOTH_SLIPPED_COST = 2.0

        /** A part of a glued run with one letter on the key beside ([besideSlip]). */
        private const val GLUED_SLIP_COST = 1.0

        /**
         * A part of two letters with one key beside ([shortBesideSlip]): what it costs, how common the word must be,
         * and how far ahead of the next word those keys reach.
         */
        private const val GLUED_SHORT_SLIP_COST = 1.5
        private const val SHORT_SLIP_FREQ = 16
        private const val SHORT_SLIP_AHEAD = 3

        /** How much the word before can lift a word towards [SURE] (no more: a rarer word is only offered). */
        private const val PAIR_HELP = 2.0

        /** After a letter that lost its vowel (« t' »): how much likelier a word starting with a vowel is. */
        private const val ELISION_HELP = 3.0

        /** A first letter changed for the key beside it ([firstKeySlip]): only for a word at least this common. */
        private const val FIRST_KEY_COMMON = 12

        /** Rewritten behind the finger (letters of the next word already typed): this far ahead of the next word at least. */
        private const val BEHIND_GAP = 8.0

        /**
         * The same when the word before is one it is known to follow (« tu peux »): that pair already lifted it
         * (in [margin]), but the slip is still a single key beside; a fast typist is often two letters on by then.
         */
        private const val BEHIND_PAIR_GAP = 6.0

        /** Two words glued ([glued]): written at once from this score, and this far ahead of any single word. */
        private const val SPLIT_SURE = 9.0
        private const val SPLIT_GAP = 3.0

        /** What each way of gluing words costs ([glued]): a key above the space bar, « n » for « n' », no key at all. */
        private const val GLUE_COST = 1.0
        private const val ELISION_COST = 0.5
        private const val MISSED_COST = 2.5

        /** The keys just above the space bar on AZERTY, touched by a thumb aiming at it. */
        private const val GLUE = "nbv'"

        /** A word of one letter, on its own: only one this common (a, à, y). */
        private const val ONE_LETTER = 15

        /** What comes before an apostrophe that stands for a lost vowel (l'heure, qu'il, jusqu'à). */
        private val ELIDED = setOf("c", "d", "j", "l", "m", "n", "s", "t", "qu", "jusqu", "lorsqu", "puisqu", "quoiqu", "quelqu", "presqu", "aujourd")

        /** The words « n' » follows (il n'y a, on n'a, je n'ai): only after them is « ilny » read as il n'y. */
        private val SUBJECTS = setOf("je", "tu", "il", "elle", "on", "nous", "vous", "ils", "elles", "ce", "ça", "cela", "qui", "rien", "personne")

        /** The same letter on the same key beside, wherever it comes ([repeatedSlips]): what that costs, as one key beside. */
        private const val REPEATED_COST = 2.0

        /**
         * Where the finger landed is known: a key read as its neighbour costing more than this (the touch well
         * inside its own key, see [TouchTrail.Taps.cost]) is never written without asking.
         */
        private const val TOUCH_SURE_SLIP = 2.5

        /** A word written without asking when nothing else is near at all ([sureOf]): this common at least. */
        private const val ALONE_FREQ = 8

        /** « scroll'et »: the word after an apostrophe meant as a space, after a word not in the list, this common at least. */
        private const val COMMON_AFTER_UNKNOWN = 12.0

        /** A noun right after a determiner glued to it ([gluedParts]): how much likelier it is there. */
        private const val DETERMINER_HELP = 4.5

        /** The determiners a noun follows (« lenclavier » → le clavier). */
        private val DETERMINERS = setOf(
            "le", "la", "les", "un", "une", "des", "du", "au", "aux", "ce", "cet", "cette", "ces",
            "mon", "ton", "son", "ma", "ta", "sa", "mes", "tes", "ses", "nos", "vos", "notre", "votre", "leur", "leurs",
        )

        /** A word the person uses counts as a common one. */
        private const val LEARNED_FREQ = 14.0

        private const val LETTERS = "abcdefghijklmnopqrstuvwxyzàâçéèêëîïôùûüœ'"

        /** Each of [LETTERS] without its accent, worked out once (not at every word searched). */
        private val FOLDED: CharArray by lazy { CharArray(LETTERS.length) { k -> fold(LETTERS[k].toString()).firstOrNull() ?: LETTERS[k] } }

        /** The letters of AZERTY's bottom row that are just above the space bar. */
        private const val NEAR_SPACE = "xcvbn"

        private val ROWS = listOf("azertyuiop" to 0.0, "qsdfghjklm" to 0.0, "wxcvbn'" to 1.5)

        private val place: Map<Char, Pair<Double, Int>> = buildMap {
            ROWS.forEachIndexed { r, (keys, shift) -> keys.forEachIndexed { i, c -> put(c, (i + shift) to r) } }
        }

        /** The keys around [c] on AZERTY (a finger landing a little beside it). */
        private val neighbourCache = java.util.concurrent.ConcurrentHashMap<Char, Set<Char>>()
        private fun neighbours(c: Char): Set<Char> = neighbourCache.getOrPut(c) {
            val (x, r) = place[c] ?: return@getOrPut emptySet()
            place.filter { (k, p) -> k != c && Math.abs(p.second - r) <= 1 && Math.abs(p.first - x) <= 1.0 }.keys
        }

        /**
         * [a] and [b] are keys touching straight on (same row, or the row above or below, at most half a key aside):
         * not only a corner. A finger slips that way far more often than to a corner key.
         */
        private fun straightBeside(a: Char, b: Char): Boolean {
            val (xa, ra) = place[a] ?: return false
            val (xb, rb) = place[b] ?: return false
            val dx = Math.abs(xa - xb)
            val dr = Math.abs(ra - rb)
            return (dr == 0 && dx <= 1.0) || (dr == 1 && dx <= 0.5)
        }

        /** The keys right beside [c] on AZERTY (none for a sign or an accented letter). */
        fun besideKeys(c: Char): Set<Char> = neighbours(c)

        /** [a] and [b] are keys right beside each other on AZERTY (accents left aside). */
        fun besideKey(a: Char, b: Char): Boolean {
            val x = fold(a.lowercaseChar().toString()).firstOrNull() ?: return false
            val y = fold(b.lowercaseChar().toString()).firstOrNull() ?: return false
            return y in neighbours(x)
        }

        /** Letters only (an apostrophe or a hyphen inside): a word, not a number, an address, a code. */
        private fun plain(s: String) = s.isNotEmpty() && s.first().isLetter() && s.all { it.isLetter() || it == '\'' || it == '’' || it == '-' }

        private fun norm(s: String) = s.lowercase().replace('’', '\'')

        /** Starts with a vowel or an h (accents and œ too): what a letter that lost its vowel can come before. */
        fun startsVowel(s: String): Boolean = fold(s.take(1)).lowercase().firstOrNull()?.let { it in "aeiouyh" } == true

        /** Without accents (œ, æ as two letters). */
        fun fold(s: String): String = Normalizer.normalize(s.replace("œ", "oe").replace("æ", "ae"), Normalizer.Form.NFD)
            .filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }

        /** Reads the list: « word<TAB>frequency », sorted, lines starting with # skipped. */
        fun read(reader: BufferedReader): Speller {
            val words = ArrayList<String>(130_000)
            val freq = ArrayList<Byte>(130_000)
            reader.forEachLine { line ->
                if (line.isEmpty() || line.startsWith("#")) return@forEachLine
                val tab = line.indexOf('\t')
                if (tab <= 0) return@forEachLine
                words += line.substring(0, tab)
                freq += (line.substring(tab + 1).toIntOrNull() ?: 0).toByte()
            }
            return Speller(words.toTypedArray(), freq.toByteArray())
        }

        fun of(vararg entries: Pair<String, Int>): Speller {
            val sorted = entries.sortedBy { it.first }
            return Speller(sorted.map { it.first }.toTypedArray(), sorted.map { it.second.toByte() }.toByteArray())
        }
    }
}
