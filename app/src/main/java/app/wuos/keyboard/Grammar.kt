package app.wuos.keyboard

import java.io.BufferedReader

/**
 * A few agreements of French, to PROPOSE (never written without a tap),
 * from the forms of Lexique 3.83 (lexique.org, CC BY-SA 4.0): each noun and
 * adjective with its gender and number, each verb with its tense and person.
 *  - the subject: « ils mange » → mangent, « nous mange » → mangeons,
 *    « tu est » → es (also past « ne », « le », « lui »… : « ils ne le mange »);
 *  - the determiner: « les chat » → chats, « un chats » → chat,
 *    « une grand » → grande (adjectives only take its gender), also over one
 *    adjective (« les petits chat » → chats).
 * Nothing else (a real grammar checker is far bigger). Without Android:
 * tested on its own (GrammarTest).
 */
class Grammar private constructor(
    /** Each noun or adjective: its forms and their « gender number » (m, f or -; s, p or -). */
    private val nouns: List<Group>,
    private val nounOf: Map<String, IntArray>,
    /** Each verb: its forms and, for each, the tenses and persons it is (« indpre3p »). */
    private val verbs: List<Map<String, List<String>>>,
    private val verbOf: Map<String, IntArray>,
    /** Each verb's infinitive (its lemma; the forms above are the conjugated ones only). */
    private val infinitives: Set<String> = emptySet(),
) {
    class Group(val adjective: Boolean, val forms: List<Pair<String, String>>)

    /**
     * The form [word] should take after the words [before] (the text before
     * it, a sentence or so), or null if it agrees, or is not known.
     */
    fun fix(before: String, word: String): String? {
        val w = word.lowercase()
        val prev = tokens(before).takeLast(4)
        if (prev.isEmpty()) return null
        return verbFix(prev, w)?.let { shaped(it, word) } ?: nounFix(prev, w)?.let { shaped(it, word) }
    }

    /** [word] is a verb: one of its conjugated forms, or its infinitive (« voit », « passer »). */
    fun isVerb(word: String): Boolean = norm(word).let { it in verbOf || it in infinitives }

    /** [word] is a verb's infinitive (« écrire »), as Lexique gives it. */
    fun isInfinitive(word: String): Boolean = norm(word) in infinitives

    /** The « gender number » of [word] as a noun (not an adjective): « clavier » → ms; empty if it is none. */
    fun nounKinds(word: String): List<String> {
        val w = norm(word)
        return nounOf[w]?.map { nouns[it] }?.filter { !it.adjective }?.flatMap { g -> g.forms.filter { it.first == w }.map { it.second } }.orEmpty()
    }

    /** [word] is a noun or an adjective (« passe », « boucher », « payes »), whatever else it is too. */
    fun isNounOrAdjective(word: String): Boolean = norm(word) in nounOf

    /** The person (« 1s », « 3p ») of the subject just before the end of [before] (« Je t' » → 1s), or null. */
    fun person(before: String): String? = subjectPerson(tokens(before).takeLast(4))

    /** [form] is a conjugated verb of [person] (« appelle », « 1s »). */
    fun agrees(form: String, person: String): Boolean =
        verbOf[norm(form)]?.any { l -> verbs[l][norm(form)].orEmpty().any { it.endsWith(person) } } == true

    private fun norm(s: String) = s.lowercase().replace('’', '\'')

    private fun verbFix(prev: List<String>, w: String): String? {
        val person = subjectPerson(prev) ?: return null
        val lemmas = verbOf[w] ?: return null
        // A form of the right person already (« mange » is 1s and 3s): it agrees.
        if (lemmas.any { l -> verbs[l][w].orEmpty().any { it.endsWith(person) } }) return null
        for (l in lemmas) {
            val tags = verbs[l][w].orEmpty()
            val tense = TENSES.firstOrNull { t -> tags.any { it.startsWith(t) } } ?: continue
            verbs[l].entries.firstOrNull { (_, ts) -> "$tense$person" in ts }?.let { return it.key }
        }
        return null
    }

    /** The subject just before (« ils », « ils ne le »…): its person (« 3p »), or null. */
    private fun subjectPerson(prev: List<String>): String? {
        // The run of little words just before: the subject is its first pronoun.
        val run = prev.takeLastWhile { it in SUBJECTS || it in CLITICS }
        return run.firstOrNull { it in SUBJECTS }?.let { SUBJECTS[it] }
    }

    private fun nounFix(prev: List<String>, w: String): String? {
        val groups = nounOf[w] ?: return null
        // The determiner just before, or before one adjective (« les petits chat »).
        val last = prev.last()
        val det = when {
            last in DETERMINERS -> last
            prev.size >= 2 && prev[prev.size - 2] in DETERMINERS && nounOf.containsKey(last) -> prev[prev.size - 2]
            else -> return null
        }
        val at = prev.lastIndexOf(det)
        // « il les mange », « je la vois »: a pronoun, not a determiner.
        if (at > 0 && (prev[at - 1] in SUBJECTS || prev[at - 1] in CLITICS)) return null
        val (gender, number) = DETERMINERS.getValue(det)
        for (g in groups.map { nouns[it] }) {
            val mine = g.forms.firstOrNull { it.first == w }?.second ?: continue
            val wantNumber = number.takeIf { it != '-' && mine[1] != '-' && mine[1] != it } ?: mine[1]
            // Only adjectives follow the determiner's gender (a noun keeps its own: « une chat » stays).
            val wantGender = if (g.adjective && gender != '-' && mine[0] != '-' && mine[0] != gender) gender else mine[0]
            if (wantNumber == mine[1] && wantGender == mine[0]) return null
            g.forms.firstOrNull { (f, gn) -> f != w && fits(gn[0], wantGender) && fits(gn[1], wantNumber) }?.let { return it.first }
        }
        return null
    }

    private fun fits(have: Char, want: Char) = want == '-' || have == '-' || have == want

    companion object {
        /** The tenses tried in this order when a form is several (« mange »: present first). */
        private val TENSES = listOf("indpre", "indimp", "indfut", "cndpre", "indpas", "subpre", "subimp")

        private val SUBJECTS = mapOf(
            "je" to "1s", "j'" to "1s", "tu" to "2s", "il" to "3s", "elle" to "3s", "on" to "3s",
            "nous" to "1p", "vous" to "2p", "ils" to "3p", "elles" to "3p",
        )

        /** Between the subject and its verb: « ne », and the pronouns (« ils ne le lui »). */
        private val CLITICS = setOf("ne", "n'", "me", "m'", "te", "t'", "se", "s'", "le", "la", "les", "l'", "lui", "leur", "y", "en")

        /** Determiner → (gender, number) it asks: m, f or - ; s, p or -. */
        private val DETERMINERS: Map<String, Pair<Char, Char>> = buildMap {
            for (d in listOf("les", "des", "mes", "tes", "ses", "nos", "vos", "leurs", "ces", "aux", "plusieurs", "quelques")) put(d, '-' to 'p')
            for (d in listOf("deux", "trois", "quatre", "cinq", "six", "sept", "huit", "neuf", "dix")) put(d, '-' to 'p')
            for (d in listOf("le", "un", "ce", "cet", "au", "du")) put(d, 'm' to 's')
            for (d in listOf("la", "une", "ma", "ta", "sa", "cette")) put(d, 'f' to 's')
            for (d in listOf("mon", "ton", "son", "notre", "votre", "chaque")) put(d, '-' to 's')
        }

        /** The words of [text], in small letters; « j'ai » gives « j' » and « ai ». */
        fun tokens(text: String): List<String> {
            val out = ArrayList<String>()
            val sb = StringBuilder()
            fun flush() { if (sb.isNotEmpty()) { out += sb.toString(); sb.clear() } }
            for (ch in text.lowercase().replace('’', '\'')) {
                when {
                    ch.isLetter() || ch == '-' -> sb.append(ch)
                    ch == '\'' -> { sb.append(ch); flush() }
                    // A full stop, a comma…: what is before is another sentence or part.
                    ch in ".!?;:,\n" -> { flush(); out.clear() }
                    else -> flush()
                }
            }
            flush()
            return out
        }

        private fun shaped(word: String, typed: String): String = when {
            typed.length > 1 && typed.all { !it.isLetter() || it.isUpperCase() } -> word.uppercase()
            typed.first().isUpperCase() -> word.replaceFirstChar { it.uppercase() }
            else -> word
        }

        /** Reads fr_forms.txt: « N|A<TAB>lemma<TAB>form:gn… » and « V<TAB>lemma<TAB>form:tag|tag… ». */
        fun read(reader: BufferedReader): Grammar {
            val nouns = ArrayList<Group>(20_000)
            val verbs = ArrayList<Map<String, List<String>>>(5_000)
            val nounOf = HashMap<String, MutableList<Int>>(60_000)
            val verbOf = HashMap<String, MutableList<Int>>(160_000)
            val infinitives = HashSet<String>(8_000)
            // The tags (« ms », « indpre:1s »…) are a few hundred, repeated on every line: one copy of each.
            val pool = HashMap<String, String>(1_024)
            fun shared(s: String) = pool.getOrPut(s) { s }
            reader.forEachLine { line ->
                if (line.isEmpty() || line.startsWith("#")) return@forEachLine
                val parts = line.split('\t')
                if (parts.size < 3) return@forEachLine
                val entries = parts.drop(2).mapNotNull { e -> e.indexOf(':').takeIf { it > 0 }?.let { e.substring(0, it) to shared(e.substring(it + 1)) } }
                when (parts[0]) {
                    "N", "A" -> {
                        val i = nouns.size
                        nouns += Group(parts[0] == "A", entries)
                        entries.forEach { (f, _) -> nounOf.getOrPut(f) { ArrayList(1) }.add(i) }
                    }
                    "V" -> {
                        infinitives += parts[1]
                        val i = verbs.size
                        verbs += entries.associate { (f, tags) -> f to tags.split('|').map(::shared) }
                        entries.forEach { (f, _) -> verbOf.getOrPut(f) { ArrayList(1) }.add(i) }
                    }
                }
            }
            return Grammar(nouns, nounOf.mapValues { it.value.toIntArray() }, verbs, verbOf.mapValues { it.value.toIntArray() }, infinitives)
        }
    }
}
