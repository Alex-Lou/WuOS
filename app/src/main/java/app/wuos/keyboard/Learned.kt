package app.wuos.keyboard

import java.io.File

/**
 * What the keyboard learns of the person, on the phone only (a file of WuOS,
 * never sent, never in passwords: only where the corrector is on):
 *  - in WuOS, the words they choose ([choose]: « + wsh » touched above the keys), and only those;
 *  - in WuPad, their words that are not in the dictionary (« Android », « Lumo »): learned once
 *    typed the same way three times with no correction found, or put back twice with ⌫
 *    after a correction (or once and typed once more). Then never
 *    corrected, and proposed (zndroid → Android);
 *  - the words they put one after the other (« comme ça »), to choose between two
 *    proposals by the word before. A few common pairs are known from the start.
 * Seen and forgotten in Réglages → Clavier. Without Android: tested (LearnedTest).
 * Used by the keyboard (main thread) and its proposals (background): synchronized.
 */
class Learned {
    private class Seen(var form: String, var count: Int)

    /** Words not in the dictionary, by their small letters: as typed last, and how often. */
    private val seen = HashMap<String, Seen>()
    /** « prev word » → how often typed one after the other. */
    private val pairs = HashMap<String, Int>()

    /** Changed since read or written. */
    @Volatile var dirty = false
        private set

    @Synchronized fun knows(word: String) = (seen[key(word)]?.count ?: 0) >= LEARNED

    /** One of the person's own words starts with [start] (their names, their words: never « corrected » away). */
    @Synchronized fun starts(start: String): Boolean {
        val k = key(start)
        if (k.isEmpty()) return false
        // Asked for each key near the finger at every touch: a sorted list of the learned words,
        // made again only after a change, instead of a walk through up to 3000 entries each time.
        val sorted = learnedSorted ?: java.util.TreeSet(seen.filterValues { it.count >= LEARNED }.keys).also { learnedSorted = it }
        return sorted.ceiling(k)?.startsWith(k) == true
    }

    /** The learned words' keys, sorted, for [starts]; null once anything changes (made again when next asked). */
    private var learnedSorted: java.util.TreeSet<String>? = null

    /** The learned word as the person writes it (« Android »), or null. */
    @Synchronized fun form(word: String): String? = seen[key(word)]?.takeIf { it.count >= LEARNED }?.form

    /** The learned words, A to Z. */
    @Synchronized fun words(): List<String> = seen.values.filter { it.count >= LEARNED }.map { it.form }.sortedBy { key(it) }

    /** [word], not in the dictionary, was typed and left as it was (no sure correction found for it). */
    @Synchronized fun typed(word: String) {
        val s = seen.getOrPut(key(word)) { Seen(word, 0) }
        s.form = word
        s.count++
        trim()
        learnedSorted = null
        dirty = true
    }

    /**
     * [word] was put back with ⌫ after a correction: nearly learned (typing fast, ⌫ may
     * also just start erasing it), learned the next time it is kept or left as typed.
     */
    @Synchronized fun kept(word: String) {
        val s = seen.getOrPut(key(word)) { Seen(word, 0) }
        s.form = word
        s.count = maxOf(s.count + 1, LEARNED - 1)
        trim()
        learnedSorted = null
        dirty = true
    }

    /** « + [word] » touched above the keys: kept at once, as written. */
    @Synchronized fun choose(word: String) {
        val s = seen.getOrPut(key(word)) { Seen(word, 0) }
        s.form = word
        s.count = maxOf(s.count, LEARNED)
        trim()
        learnedSorted = null
        dirty = true
    }

    /** [word] was a slip (its proposal was taken): not counted towards learning it. */
    @Synchronized fun slip(word: String) {
        val s = seen[key(word)] ?: return
        if (s.count < LEARNED) { seen.remove(key(word)); learnedSorted = null; dirty = true }
    }

    /** [word] typed just after [prev]. */
    @Synchronized fun pair(prev: String, word: String) {
        pairs.merge("${key(prev)} ${key(word)}", 1, Int::plus)
        if (pairs.size > MAX) pairs.entries.sortedBy { it.value }.take(pairs.size - MAX * 3 / 4).forEach { pairs.remove(it.key) }
        dirty = true
    }

    /** How strongly [word] follows [prev]: 0 if never (the pairs known from the start count 3). */
    @Synchronized fun follows(prev: String, word: String): Int {
        val k = "${key(prev)} ${key(word)}"
        return (pairs[k] ?: 0) + if (k in HAND) 3 else 0
    }

    /** Forgets [word] and the pairs it is in. */
    @Synchronized fun forget(word: String) {
        val k = key(word)
        seen.remove(k)
        learnedSorted = null
        pairs.keys.removeAll { it.substringBefore(' ') == k || it.substringAfter(' ') == k }
        dirty = true
    }

    @Synchronized fun clear() { seen.clear(); pairs.clear(); learnedSorted = null; dirty = true }

    /** The words not yet learned go first when there are too many. */
    private fun trim() {
        if (seen.size <= MAX) return
        seen.entries.filter { it.value.count < LEARNED }.sortedBy { it.value.count }
            .take(seen.size - MAX * 3 / 4).forEach { seen.remove(it.key) }
    }

    /** « w<TAB>form<TAB>count » and « p<TAB>prev word<TAB>count », a line each. */
    @Synchronized fun write(): String = buildString {
        seen.values.forEach { append("w\t").append(it.form).append('\t').append(it.count).append('\n') }
        pairs.forEach { (k, n) -> append("p\t").append(k).append('\t').append(n).append('\n') }
    }

    @Synchronized fun replaceWith(other: Learned) {
        seen.clear(); seen.putAll(other.seen)
        learnedSorted = null
        pairs.clear(); pairs.putAll(other.pairs)
        dirty = false
    }

    /** [other]'s words and pairs added to these (the higher count kept when both know one): nothing lost on either side. */
    @Synchronized fun absorb(other: Learned) {
        other.seen.forEach { (k, v) -> val mine = seen[k]; if (mine == null || mine.count < v.count) seen[k] = v }
        learnedSorted = null
        other.pairs.forEach { (k, n) -> if ((pairs[k] ?: 0) < n) pairs[k] = n }
        dirty = true
    }

    @Synchronized fun save(file: File) {
        runCatching { file.writeText(write()); dirty = false }
    }

    companion object {
        /** Typed three times (or kept twice with ⌫): learned. A typo slipping through twice is not. */
        const val LEARNED = 3
        private const val MAX = 3000
        const val FILE = "keyboard_words.txt"

        /** Pairs common enough to know from the start. */
        private val HAND = setOf(
            "comme ça", "ça va", "je suis", "tu es", "il est", "elle est", "je vais", "on va", "je pense",
            "tu peux", "je peux", "de rien", "merci beaucoup", "bonne nuit", "bonne journée", "bonne soirée",
            "à demain", "à plus", "pas de", "tout le", "c'est ça", "il y", "je t'aime", "je sais",
            // Also choose the accents of a word typed without them (« des pates » → pâtes, not pâtés): Speller.accentsAfter.
            "des pâtes", "les pâtes", "de pâtes",
        )

        /** May « + [word] » be offered: one word of two letters or more (not « l heure », not « 20h »). */
        fun choosable(word: String) = word.length >= 2 && word.first().isLetter() && word.last().isLetter() &&
            word.all { it.isLetter() || it == '\'' || it == '’' || it == '-' }

        private fun key(word: String) = word.lowercase().replace('’', '\'')

        fun read(text: String): Learned {
            val l = Learned()
            text.lineSequence().forEach { line ->
                val parts = line.split('\t')
                val n = parts.getOrNull(2)?.toIntOrNull() ?: return@forEach
                when (parts[0]) {
                    "w" -> if (parts[1].isNotEmpty()) l.seen[key(parts[1])] = Seen(parts[1], n)
                    "p" -> if (' ' in parts[1]) l.pairs[parts[1]] = n
                }
            }
            return l
        }

        fun load(file: File): Learned = runCatching { read(file.readText()) }.getOrElse { Learned() }

        /**
         * The word just before [last], at the end of [text] (« … comme cz » → comme),
         * or null: none, or a full stop, a comma… between them (another sentence).
         */
        fun wordBefore(text: CharSequence, last: String): String? {
            val s = text.toString()
            if (!s.endsWith(last)) return null
            val head = s.dropLast(last.length)
            if (head.isEmpty() || !head.last().isWhitespace()) return null
            val word = head.trimEnd().takeLastWhile { it.isLetter() || it == '\'' || it == '’' || it == '-' }
            return word.takeIf { it.isNotEmpty() && it.first().isLetter() }
        }
    }
}
