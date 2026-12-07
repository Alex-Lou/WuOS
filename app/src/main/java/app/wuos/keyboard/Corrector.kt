package app.wuos.keyboard

/**
 * The light French corrector (Réglages → Clavier, off by default): when a
 * word ends (space or punctuation), a few words typed without their accent,
 * cedilla or apostrophe get them back: « ca » → « ça », « jai » → « j'ai ».
 *
 * A short list written by hand, nothing else: only forms that are not
 * French words themselves, so it never changes a word that was right.
 * Pairs where both are words (a/à, ou/où, la/là, sur/sûr, du/dû, sa/ça,
 * cote/côte…) are left alone on purpose. One exception, on purpose: the
 * 1990 spellings without ^ (ile, gout, aout, diner, connait, parait, plait)
 * get the usual ^. No dictionary, no network. Tested.
 */
object Corrector {
    /** What ends a word: the last word is looked at when one of these is typed. */
    const val ENDS = " ,.;:!?"

    data class Fix(val word: String, val replacement: String)

    private val words: Map<String, String> = mapOf(
        // cedilla
        "ca" to "ça", "francais" to "français", "francaise" to "française", "garcon" to "garçon", "lecon" to "leçon",
        "recu" to "reçu", "recue" to "reçue", "decu" to "déçu", "decue" to "déçue",
        // grave and circumflex accents
        "deja" to "déjà", "voila" to "voilà", "tres" to "très", "apres" to "après", "pres" to "près",
        "meme" to "même", "memes" to "mêmes", "etre" to "être", "etes" to "êtes", "peutetre" to "peut-être",
        "bientot" to "bientôt", "plutot" to "plutôt", "aussitot" to "aussitôt", "tot" to "tôt",
        "hopital" to "hôpital", "fenetre" to "fenêtre", "tete" to "tête", "fete" to "fête", "bete" to "bête",
        "arret" to "arrêt", "interet" to "intérêt", "pret" to "prêt", "prete" to "prête", "reve" to "rêve",
        "gout" to "goût", "aout" to "août", "age" to "âge", "chateau" to "château", "gateau" to "gâteau",
        "theatre" to "théâtre", "ile" to "île", "diner" to "dîner", "connait" to "connaît", "parait" to "paraît", "plait" to "plaît",
        "frere" to "frère", "freres" to "frères", "mere" to "mère", "pere" to "père",
        "derniere" to "dernière", "premiere" to "première", "deuxieme" to "deuxième", "troisieme" to "troisième",
        "probleme" to "problème", "problemes" to "problèmes", "systeme" to "système", "theme" to "thème",
        // acute accents
        "etait" to "était", "etais" to "étais", "etaient" to "étaient", "ete" to "été", "etat" to "état",
        "ecole" to "école", "ecrire" to "écrire", "ecrit" to "écrit", "ecoute" to "écoute", "ecouter" to "écouter",
        "equipe" to "équipe", "eglise" to "église", "etude" to "étude", "etudes" to "études", "etudiant" to "étudiant",
        "epoque" to "époque", "evidemment" to "évidemment", "eviter" to "éviter", "etoile" to "étoile", "etrange" to "étrange",
        "numero" to "numéro", "telephone" to "téléphone", "cafe" to "café", "idee" to "idée", "idees" to "idées",
        "annee" to "année", "annees" to "années", "journee" to "journée", "soiree" to "soirée",
        "desole" to "désolé", "desolee" to "désolée",
        // œ
        "coeur" to "cœur", "soeur" to "sœur", "oeil" to "œil", "oeuvre" to "œuvre", "oeuf" to "œuf", "voeu" to "vœu", "voeux" to "vœux",
        // apostrophes forgotten
        "jai" to "j'ai", "cest" to "c'est", "cetait" to "c'était", "jetais" to "j'étais", "javais" to "j'avais",
        "jaime" to "j'aime", "jespere" to "j'espère", "jarrive" to "j'arrive", "jen" to "j'en", "jy" to "j'y",
        "quil" to "qu'il", "quils" to "qu'ils", "quon" to "qu'on", "nest" to "n'est", "lautre" to "l'autre",
        "daccord" to "d'accord", "aujourdhui" to "aujourd'hui", "quelquun" to "quelqu'un", "nimporte" to "n'importe", "jusqua" to "jusqu'à",
        // two words stuck together
        "parceque" to "parce que", "biensur" to "bien sûr",
        // letters left out of a very common word (« cment », as in a quick text)
        "cment" to "comment",
    )

    /** The hand list's form of [word] (« jai » → j'ai), in small letters, or null. */
    fun hand(word: String): String? = words[word.lowercase()]

    /** Signs that may stand just before a word (a space, an apostrophe, an opening quote or bracket). */
    private const val BEFORE = "'’(«\"“["

    /**
     * The last word of [before] (the text before the cursor) and what it becomes,
     * or null: not in the list, part of something else (a link, a number, an
     * address, a #tag), or [kept] (the word put back with ⌫ just before).
     */
    fun fixLast(before: CharSequence, kept: String? = null): Fix? {
        elided(before)?.let { if (it.word.lowercase() != kept) return it }
        val word = before.takeLastWhile { it.isLetter() }.toString()
        if (word.length < 2) return null
        val previous = before.getOrNull(before.length - word.length - 1)
        if (previous != null && !previous.isWhitespace() && previous !in BEFORE) return null
        val lower = word.lowercase()
        if (lower == kept) return null
        val target = words[lower] ?: return null
        return Fix(word, shapedLike(target, word))
    }

    /**
     * The letters that lose their vowel before a vowel: « t en » is t'en, « jusqu a » jusqu'a (then à). A lone
     * one of these is never a word.
     */
    private val ELIDING = setOf("c", "d", "j", "l", "m", "n", "s", "t", "qu", "jusqu", "lorsqu", "puisqu")

    /**
     * « t en » → t'en, « j ai » → j'ai, « c etait » → c'était: a lone [ELIDING]
     * then a word that starts with a vowel or h (that word also fixed by the list).
     * Also « qu,on » → qu'on: the comma (on the bottom row, under the apostrophe's corner) touched for the
     * apostrophe, with no space on either side: between two letters, French never puts a comma like that.
     */
    private fun elided(before: CharSequence): Fix? {
        val word = before.takeLastWhile { it.isLetter() }.toString()
        if (word.isEmpty() || word[0].lowercaseChar() !in "aeiouyhàâéèêîôû") return null
        val rest = before.dropLast(word.length)
        if (!rest.endsWith(" ") && !rest.endsWith(",")) return null
        val gap = rest.last()
        val head = rest.dropLast(1).takeLastWhile { it.isLetter() }.toString()
        if (head.lowercase() !in ELIDING) return null
        val previous = before.getOrNull(rest.length - 2 - head.length)
        if (previous != null && !previous.isWhitespace() && previous !in BEFORE) return null
        // After a number the letter is a unit (« 3 m en hauteur »), not one that lost its vowel.
        if (rest.dropLast(1 + head.length).trimEnd().lastOrNull()?.isDigit() == true) return null
        // « j a », « c a », « s a », « d a » make nothing French (j'ai, ça…): left for the person to see.
        if (head.lowercase() in setOf("c", "d", "j", "s") && word.lowercase() in setOf("a", "à")) return null
        val fixed = words[word.lowercase()]?.let { shapedLike(it, word) } ?: word
        return Fix("$head$gap$word", "$head'$fixed")
    }

    /** « Ca » → « Ça », « CA » → « ÇA »: the capitals of what was typed. */
    private fun shapedLike(target: String, typed: String): String = when {
        typed.length > 1 && typed.all { it.isUpperCase() } -> target.uppercase()
        typed[0].isUpperCase() -> target.replaceFirstChar { it.uppercase() }
        else -> target
    }
}
