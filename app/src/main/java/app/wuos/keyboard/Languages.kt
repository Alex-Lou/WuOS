package app.wuos.keyboard

import java.io.BufferedReader

/** The language being written, as the words themselves tell it. */
enum class Spoken { FRENCH, SPANISH, ENGLISH }

/**
 * Tells French, Spanish and English apart from the last words typed, on the phone, nothing sent: the French
 * corrections, proposals, spaces and learned words are for French only (« hola » became « holà », « the » « thé »,
 * « tengo » « te go »). 49 000 words with how often each language uses them, accents dropped as many type without
 * them (wordfreq 3.1.1, Robyn Speer, data CC BY-SA 4.0). Without Android: tested (LanguagesTest).
 */
class Languages private constructor(private val words: Array<String>, private val freq: ByteArray) {

    /**
     * The language of the end of [text]: each word weighs what it says, the last ones the most ([DECAY]), so a
     * language changed in the middle of a message is followed within a word or two, while one foreign word in a
     * French sentence (« un film cool ») changes nothing. French unless another is clearly ahead ([MARGIN]).
     */
    fun of(text: CharSequence): Spoken {
        var spanish = 0f
        var english = 0f
        for (m in WORD.findAll(text)) {
            val i = words.binarySearch(Speller.fold(m.value.lowercase()))
            if (i < 0) continue // a name, a slip, « wsh »: says nothing
            val french = zipf(i, 0)
            spanish = spanish * DECAY + (zipf(i, 1) - french).coerceIn(-MOST, MOST)
            english = english * DECAY + (zipf(i, 2) - french).coerceIn(-MOST, MOST)
        }
        return when {
            maxOf(spanish, english) < MARGIN -> Spoken.FRENCH
            spanish >= english -> Spoken.SPANISH
            else -> Spoken.ENGLISH
        }
    }

    /** How often a language uses the word (Zipf: 1 almost never, 7 the commonest). */
    private fun zipf(word: Int, language: Int) = maxOf(freq[word * 3 + language] / 10f, 1f)

    companion object {
        const val FILE = "languages.txt"
        private const val DECAY = 0.6f
        private const val MARGIN = 1.5f
        /** One word alone never says more than this. */
        private const val MOST = 3.5f
        /** Two letters at least: « l », « t », « a », « y » are in all of them. */
        private val WORD = Regex("\\p{L}{2,}")

        /** « word<TAB>French<TAB>Spanish<TAB>English », sorted; lines starting with # skipped. */
        fun read(reader: BufferedReader): Languages {
            val words = ArrayList<String>(50_000)
            val freq = java.io.ByteArrayOutputStream(150_000)
            reader.forEachLine { line ->
                if (line.startsWith("#")) return@forEachLine
                val p = line.split('\t')
                if (p.size != 4) return@forEachLine
                words += p[0]
                for (k in 1..3) freq.write(p[k].toInt())
            }
            return Languages(words.toTypedArray(), freq.toByteArray())
        }
    }
}
