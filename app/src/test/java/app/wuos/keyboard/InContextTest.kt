package app.wuos.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The words around the one just ended, with the real dictionary: the apostrophe typed as a space
 * (« l heure »), a first letter on the key beside (« t zcris »), « a » or « à », « pâtes » or « pâtés ».
 */
class InContextTest {
    private val fr get() = SpellerTest.fr

    /** The verbs' forms, given to [InContext.atEnd] as the keyboard does once they are read. */
    private val forms get() = GrammarTest.fr

    /** What the word ended at the end of [before] becomes (as at a space), or null. */
    private fun fixed(before: String, learned: Learned = Learned(), kept: String? = null) =
        InContext.atEnd(before, InContext.lastWord(before, fr), fr, learned, kept, forms)

    /** [before] once its last word ended: rewritten, or as it was. */
    private fun after(before: String, learned: Learned = Learned()) =
        fixed(before, learned)?.let { before.dropLast(it.word.length) + it.replacement } ?: before

    /**
     * [typed] as the keyboard leaves it, key after key: at each space or mark what [InContext.atEnd] puts
     * right, else the sure fix of a slip ([Speller.guessed], as the keyboard writes it just after the space,
     * the next letter not typed yet, or [ahead] letters of it already typed: a fast typist), and at the end ↵
     * (a message sent).
     */
    private fun type(typed: String, learned: Learned = Learned(), ahead: Int = 0): String {
        var text = ""
        for (ch in typed) {
            if (ch !in Corrector.ENDS) { text += ch; continue }
            // « donne . » → donne.: no space before . or , (as the keyboard does, « Espace avant » on).
            if (FrenchSpaces.dropsSpace(text, ch.toString())) { text = text.dropLast(1) + ch; continue }
            val before = text.takeLast(48)
            val word = InContext.lastWord(before, fr)
            val known = word != null && learned.knows(word)
            val fix = if (!known) InContext.atEnd(before, word, fr, learned, null, forms) else null
            if (fix != null) { text = text.dropLast(fix.word.length) + fix.replacement + ch; continue }
            text += ch
            // « on'mange »: the apostrophe touched for the space, the whole run read as words glued (as the keyboard does).
            val glued = if (word != null) InContext.apostropheGlued(before, word, fr, learned) else null
            if (glued != null) {
                val g = fr.guessed(glued, Learned.wordBefore(before, glued), learned)
                val sure = g.sure ?: continue
                text = text.dropLast(glued.length + 1) + sure + ch
                continue
            }
            if (word == null || known || fr.isWord(word)) continue
            val prev = Learned.wordBefore(before, word) ?: InContext.elidedBefore(before, word)
            val g = fr.guessed(word, prev, learned)
            val sure = g.sure ?: continue
            if (!fr.mayFixBehind(word, sure, ahead, g.margin, learned, prev)) continue
            val (was, now) = InContext.withElision(before.dropLast(word.length), word, sure)
            text = text.dropLast(was.length + 1) + now + ch
        }
        val word = InContext.lastWord(text, fr)
        val fix = InContext.atEnd(text.takeLast(48), word, fr, learned, null, forms) ?: return text
        return text.dropLast(fix.word.length) + fix.replacement
    }

    // ——— The user's second fast try, measured ———

    @Test fun theMeasuredMessageComesOutAsMeant() {
        val typed = "Je t zcris vite ce soir : on mange quoi ? J'aimerais bien des pates, mais il n'y en a plus. " +
            "Tu peux passer au magasin avant de rentrer ? Merci a tout a l heure"
        // As meant: « Je t'écris vite ce soir : on mange quoi ? J'aimerais bien des pâtes, mais il n'y en a plus.
        // Tu peux passer au magasin avant de rentrer ? Merci, à tout à l'heure ! », less what was never typed:
        // the comma after « Merci » and the final « ! » (nothing guesses those; they are left to her).
        val meant = "Je t'écris vite ce soir : on mange quoi ? J'aimerais bien des pâtes, mais il n'y en a plus. " +
            "Tu peux passer au magasin avant de rentrer ? Merci à tout à l'heure"
        assertEquals(meant, type(typed))
    }

    // ——— The user's third fast try, measured ———

    /** Without the spaces French puts before : ? ! (she types none; nothing adds them). */
    private fun noFrenchSpaces(s: String) = s.replace(Regex(" +([:?!])"), "$1")

    @Test fun theThirdMeasuredMessageComesOutAsMeant() {
        // As she typed it, fast: each word ended by what she typed after it (« pates » by a comma, « a » after
        // « Merci, »), the next word's letters already typed when a slip's fix is found (two of them).
        val typed = "Je t'écris vite ce soir: on mange quoi? J'aimerais bien des pates, mais il n'yen a plus. " +
            "Tu oeux passer au magasin avant de rentrer ? Merci, a toute a l'heure!"
        val meant = "Je t'écris vite ce soir : on mange quoi ? J'aimerais bien des pâtes, mais il n'y en a plus. " +
            "Tu peux passer au magasin avant de rentrer ? Merci, à tout à l'heure !"
        assertEquals(noFrenchSpaces(meant), noFrenchSpaces(type(typed, ahead = 2)))
        // And the sure fix found at once, before the next letter.
        assertEquals(noFrenchSpaces(meant), noFrenchSpaces(type(typed)))
    }

    // ——— The owner's try with « Son clavier » on ———

    @Test fun theOwnersMessageComesOutAsMeant() {
        // As committed in the app, the slips put back (« tout à l'heure », « sœur », « gâteau », « déjà » typed as such).
        val typed = "Salut ma chérie, tu oeux passer a la boulangerie tout à l'heure? Il n'y en a plus a la maison. " +
            "Ce soir je fais des payes a la crème, et merci a ta soeur pour le gateau d'hier, il était deja fini avant mninuit ! " +
            "On se voit a quelle heure ? Je t'appele des quznjensuisnsoeti du travail."
        val meant = "Salut ma chérie, tu peux passer à la boulangerie tout à l'heure ? Il n'y en a plus à la maison. " +
            "Ce soir je fais des pâtes à la crème, et merci à ta sœur pour le gâteau d'hier, il était déjà fini avant minuit ! " +
            "On se voit à quelle heure ? Je t'appelle dès que je suis sorti du travail."
        assertEquals(noFrenchSpaces(meant), noFrenchSpaces(type(typed)))
    }

    @Test fun tuOeuxIsPeuxEvenWhenTuVeuxIsHerHabit() {
        // « tu veux » typed often: v is far from o, so the habit no longer makes « veux » as likely as « peux ».
        val habit = Learned().apply { repeat(6) { pair("tu", "veux") } }
        val g = fr.guessed("oeux", "tu", habit)
        assertEquals("peux", g.sure)
        assertTrue(fr.mayFixBehind("oeux", "peux", 2, g.margin, habit, "tu"))
        assertEquals("tu peux passer", type("tu oeux passer", habit, ahead = 2))
    }

    @Test fun aAfterAVerbOrPlusIsAGrave() {
        assertEquals("tu peux passer à", after("tu peux passer a"))
        assertEquals("On se voit à", after("On se voit a"))
        assertEquals("je passe à", after("je passe a"))
        assertEquals("il n'y en a plus à", after("il n'y en a plus a"))
        assertEquals("On se voit à quelle heure", type("On se voit a quelle heure"))
        // The verb « a » stays: after its subject, a noun, a name, or a clause of its own.
        for (s in listOf(
            "il a la", "elle a la", "on a la", "on a quelle", "Il a quel", "il y a", "y a", "qui a", "Paul a",
            "la passe a", "la porte a", "Voyager a", "celui qui gagne a", "ce que tu fais a", "il a mangé puis a", "le dîner a",
        )) assertEquals(s, s, after(s))
        assertEquals("il n'y en a plus", type("il n'y en a plus"))
        assertEquals("on a quelle heure", type("on a quelle heure"))
    }

    @Test fun aDishAlaCreme() {
        assertEquals("des pâtes à la crème", after("des payes a la crème"))
        assertEquals("des tartes à la crème", after("des tartes a la crème"))
        assertEquals("Ce soir je fais des pâtes à la crème, et", type("Ce soir je fais des payes a la crème, et"))
        // Not a dish, or the verb: left as typed. A real word one key from no dish: never changed.
        for (s in listOf("elle a la crème", "on a la crème", "mon fils a la crème", "il y a la crème", "des poules a la crème", "des payes a la"))
            assertEquals(s, s, after(s))
        assertEquals("je fais des payes", after("je fais des payes"))
    }

    @Test fun aVerbAfterItsSubjectIsNeverAParticiple() {
        assertEquals("Je t'appelle", after("Je t'appele"))
        assertEquals("Je l'appelle", after("Je l'appele"))
        assertEquals("il m'appelle", after("il m'appele"))
        assertEquals("il jette", after("il jette"))
        assertEquals("il jette", after("il jete"))
        // Without the verbs' forms (not read yet): not « appelé » either, left to the proposals.
        assertNull(InContext.atEnd("Je t'appele", "appele", fr, Learned(), null))
        // Where a participle can come, its accents as before.
        assertEquals("Elle m'a appelé", after("Elle m'a appele"))
        assertEquals("il est allé", after("il est alle"))
        assertEquals("l'invite", after("l'invite")) // a word already: untouched
    }

    @Test fun desQueIsDesQue() {
        assertEquals("dès que", after("des que"))
        assertEquals("Dès qu'il", after("Des qu'il"))
        assertEquals("des questions", after("des questions"))
        assertEquals("dès que je suis sorti ", type("des quznjensuisnsoeti "))
    }

    @Test fun manyWordsGluedWithSlips() {
        // Three keys above the space bar for its spaces, and a key beside in two of the words.
        assertEquals("que je suis sorti", fr.glued("quznjensuisnsoeti")?.first)
        assertEquals("que je suis sorti", fr.guessed("quznjensuisnsoeti", "des").sure)
        assertEquals("des quznjensuisnsoeti du" to "dès que je suis sorti du",
            InContext.withElision("Je t'appelle des ", "quznjensuisnsoeti", "que je suis sorti").let { (a, b) -> "$a du" to "$b du" })
        // Typing on fast: so many words glued are put apart even with the next word started.
        val g = fr.guessed("quznjensuisnsoeti", "des")
        assertTrue(fr.mayFixBehind("quznjensuisnsoeti", g.sure!!, 3, g.margin))
        assertEquals("dès que je suis sorti du travail", type("des quznjensuisnsoeti du travail", ahead = 3))
    }

    @Test fun oneStrayLetterInALongWord() {
        assertEquals("minuit", fr.guessed("mninuit", "avant").sure)
        assertEquals("fini avant minuit !", type("fini avant mninuit !"))
        // Valid words stay as they are.
        for (w in listOf("minuit", "payes", "passer", "appelle", "appelé", "sortie", "quelle")) assertNull(w, fr.guessed(w).sure)
    }

    @Test fun pastaEndedByACommaOrAMark() {
        assertEquals("des pâtes", after("des pates"))
        assertEquals("bien des pâtes, mais", type("bien des pates, mais"))
        assertEquals("des pâtes.", type("des pates."))
        // Paws are a word: never touched.
        assertEquals("des pattes, mais", type("des pattes, mais"))
        assertNull(fixed("des pattes"))
    }

    @Test fun aFirstLetterSlipAfterTheWordItFollows() {
        // « tu peux » is a pair known from the start: two letters into the next word, still fixed.
        val g = fr.guessed("oeux", "Tu", Learned())
        assertEquals("peux", g.sure)
        assertTrue(fr.mayFixBehind("oeux", "peux", 2, g.margin, Learned(), "Tu"))
        assertEquals("Tu peux passer", type("Tu oeux passer", ahead = 2))
        // Without that word before: peux, veux, deux… only proposed, never written (nor œufs, nor yeux).
        assertNull(fr.guessed("oeux").sure)
        assertNull(fr.guessed("oeux", "des").sure)
        assertEquals("des oeux mais", type("des oeux mais", ahead = 2))
        // The same margin without a pair known: left as typed once she typed on.
        assertFalse(fr.mayFixBehind("oeux", "peux", 2, g.margin, Learned()))
        // Eggs are a word: never touched.
        assertEquals("des oeufs mais", type("des oeufs mais", ahead = 2))
    }

    @Test fun aMissedSpaceAfterY() {
        assertEquals("il n'y en", after("il n'yen"))
        assertEquals("Il n'y a", after("Il n'ya"))
        assertEquals("j'y vais", after("j'yvais"))
        assertEquals("il y a", after("il ya"))
        assertEquals("il y en", after("il yen"))
        assertEquals("il n'y en a plus.", type("il n'yen a plus."))
        assertEquals(Corrector.Fix("yen", "y en"), fixed("il n'yen"))
        // The currency, and anything not after « n' » or a subject: left alone.
        for (s in listOf("le yen", "du yen", "yen", "un yen", "il n'yeux", "l'yeti")) assertNull(s, fixed(s))
        assertNull(fixed("il n'yen", kept = "yen")) // put back with ⌫
    }

    @Test fun aAfterMerciAndAComma() {
        assertEquals("Merci, à", after("Merci, a"))
        assertEquals("merci, à demain", type("merci, a demain"))
        // After a comma, only « merci »: anything else may be the subject.
        assertNull(fixed("Paul, a"))
        assertNull(fixed("Paul, lui, a plus"))
        assertNull(fixed("Merci, a", kept = "a"))
    }

    @Test fun touteAlHeureIsToutAlHeure() {
        assertEquals("à tout à l'heure", after("à toute a l'heure"))
        assertEquals("tout à l'heure", after("toute a l'heure"))
        assertEquals("À tout à l'heure", after("À toute à l'heure"))
        assertEquals("À tout à l'heure", type("A toute a l heure"))
        assertEquals(Corrector.Fix("toute a l'heure", "tout à l'heure"), fixed("à toute a l'heure"))
        // Anywhere else « toute » stays, and the verb « a » too.
        assertEquals("toute la journée", type("toute la journée"))
        assertEquals("il a toute sa tête", type("il a toute sa tête"))
        assertNull(fixed("il a toute"))
        assertNull(fixed("toute a fait"))
    }

    // ——— 1. The apostrophe typed as a space ———

    @Test fun aLoneLetterBeforeAVowelGetsItsApostrophe() {
        assertEquals("à l'heure", after("à l heure"))
        assertEquals("Je t'écris", after("Je t ecris")) // the accents of the word after put back too
        assertEquals("j'ai", after("j ai"))
        assertEquals("J'ai", after("J ai"))
        assertEquals("Je pense qu'il", after("Je pense qu il"))
        assertEquals("Lorsqu'on", after("Lorsqu on"))
        assertEquals("Puisqu'il", after("Puisqu il"))
        assertEquals("jusqu'à", after("jusqu a"))
        assertEquals("il m'aime", after("il m aime"))
    }

    @Test fun theApostropheOnlyWhenItMakesFrench() {
        assertNull(fixed("j azerty"))  // not a word after it
        assertNull(fixed("j a"))       // « j'a » is nothing
        assertNull(fixed("c a"))
        assertNull(fixed("3 m en"))    // a unit after a number
        assertNull(fixed("il y a"))    // « y », « a »: words of their own
        assertNull(fixed("Tu prends la l")) // « l » alone at the end of a message: left as it is
        assertEquals("Tu prends la l", type("Tu prends la l"))
        assertNull(fixed("t en", kept = "t en")) // put back with ⌫
    }

    @Test fun oneBackspacePutsBackAllThatWasTyped() {
        // One change, from the first word touched: what ⌫ puts back is exactly what was typed.
        assertEquals(Corrector.Fix("a l heure", "à l'heure"), fixed("Merci à tout a l heure"))
        assertEquals(Corrector.Fix("t ecris", "t'écris"), fixed("Je t ecris"))
    }

    // ——— 2. A first letter on the key beside ———

    @Test fun aFirstLetterOnTheKeyBesideAfterAnElision() {
        assertEquals("écris", fr.guessed("zcris", "t").sure)
        assertEquals("écris", fr.guessed("zcris", "t'").sure)
        // Written joined to the lone letter: « t zcris » → t'écris.
        assertEquals("t zcris" to "t'écris", InContext.withElision("Je t ", "zcris", "écris"))
        assertEquals("zcris" to "écris", InContext.withElision("Je ", "zcris", "écris"))
        assertEquals("t'", InContext.elidedBefore("Je t'zcris", "zcris"))
        assertEquals("Je t'écris vite", type("Je t'zcris vite"))
    }

    @Test fun aFirstLetterIsNotChangedWhenUnsure() {
        // Alone, « zcris » could as well be « cris »: only proposed, never written by itself.
        assertNull(fr.guessed("zcris").sure)
        // Too short to be sure of a key beside.
        assertNull(fr.guessed("zst", "t").sure)
        // A word of hers starting with another letter: never « corrected ».
        val mine = Learned().apply { kept("zcris"); kept("zcris") }
        assertNull(fr.guessed("zcris", "t", mine).sure)
        assertEquals("Je t zcris ", type("Je t zcris ", mine))
        // A real word is never touched.
        assertNull(fr.guessed("cris", "t").sure)
    }

    // ——— 3. Accents chosen by the word before ———

    @Test fun pastaAfterDes() {
        assertEquals("des pâtes", after("des pates"))
        assertEquals("Les pâtes", after("Les pates"))
        // She writes « des pâtés » too: unsure, left as typed (then proposed).
        val both = Learned().apply { pair("des", "pâtés") }
        assertNull(fixed("des pates", both))
        // No word before that chooses: left as typed.
        assertNull(fixed("pates"))
    }

    @Test fun aBecomesAGraveOnlyWhenSure() {
        assertEquals("Merci à", after("Merci a"))
        assertEquals("c'est à", after("c'est a"))
        assertEquals("je vais à", after("je vais a"))
        assertEquals("jusqu'à", after("jusqu'a"))
        assertEquals("tout à l'heure", after("tout a l'heure"))
        assertEquals("tout à fait", after("tout a fait"))
        assertEquals("À demain", after("A demain"))
        assertEquals("Ok. à plus", after("Ok. a plus"))
        assertEquals("à bientôt", after("a bientot"))
        assertEquals("Merci à tout à l'heure", type("Merci a tout a l heure"))
    }

    @Test fun theVerbAStaysA() {
        for (s in listOf("il a", "elle a", "on a", "qui a", "il y a", "il n'a", "Paul a")) assertNull(s, fixed(s))
        assertEquals("il a mangé", type("il a mangé"))
        assertEquals("Il a demain un rendez-vous", type("Il a demain un rendez-vous"))
        assertEquals("Paul a bientôt fini", type("Paul a bientot fini"))
        assertNull(fixed("tout a changé"))   // « tout a changé »: the verb
        assertNull(fixed("Paul, lui, a plus")) // after a comma: maybe its subject
        assertNull(fixed("il n'y en a plus"))
        assertNull(fixed("Merci a", kept = "a")) // put back with ⌫
    }

    // ——— The owner's own slips, typed on AZERTY ———

    @Test fun aPossessiveOneKeyAwayBeforeANoun() {
        assertEquals("je vais t'écrire avec mon clavier ", type("je vais t'écrire avec min clavier "))
        assertEquals("avec mon clavier ", type("avec min clavier "))
        // « min » stays where it is meant (minutes, after a number) or where no noun follows.
        assertEquals("il reste 5 min clavier ", type("il reste 5 min clavier "))
        assertEquals("avec min ", type("avec min "))
        assertEquals("la min ", type("la min "))
    }

    @Test fun aSetPhraseWithItsSlips() {
        assertEquals("au fur et à mesure ", type("au fut et a mesure "))
        assertEquals("au fur et à mesure ", type("au fur et à mesure "))
        assertEquals("il fut et a ", type("il fut et a "))
    }

    @Test fun aCommaForTheApostrophe() {
        assertEquals("qu'on va ", type("qu,on va "))
        assertEquals("C'est ", type("C,est "))
        // Numbers and other letters keep their comma.
        assertEquals("3,5 ", type("3,5 "))
        assertEquals("a,b ", type("a,b "))
        assertEquals("qu,azerty ", type("qu,azerty "))
    }

    @Test fun anInfinitiveAfterAller() {
        assertEquals("je vais t'écrire ", type("je vais t écrite "))
        assertEquals("je vais t'écrire ", type("je vais t'écrite "))
        for (s in listOf("la lettre écrite ", "je vais bien ", "ça va vite ", "il va mieux ")) assertEquals(s, type(s))
    }

    @Test fun theSameKeyBesideTwiceInALongWord() {
        assertEquals("progresser ", type("progrzsszr "))
    }

    @Test fun aDeterminerGluedByN() {
        assertEquals("le correcteur ", type("lencorrecteur "))
        assertEquals("le clavier ", type("lenclavier "))
        assertEquals("lenteur ", type("lenteur "))
    }

    @Test fun aSpaceForTheApostropheAndAKeyBesideInTheVerb() {
        assertEquals("Je l'active comment ", type("Je l actice comment "))
        assertEquals("Je l'active ", type("Je l'actice "))
    }

    @Test fun anApostropheForTheSpace() {
        assertEquals("scroll et ", type("scroll'et "))
        assertEquals("me mettez ", type("me'mettez "))
        for (s in listOf("l'heure ", "aujourd'hui ", "qu'il ", "don't ")) assertEquals(s, type(s))
    }

    @Test fun aSubjectOneKeyAway() {
        assertEquals("tu vois ", type("ru vois "))
        assertEquals("Tu vois ", type("Ru vois "))
        assertEquals("Le ru coule ", type("Le ru coule "))
    }

    // ——— The owner's fourth try (AZERTY, as committed in the app) ———

    @Test fun theFourthMeasuredMessageComesOutAsMeant() {
        val typed = "Ok je tapenzu hasard histoire de voir ce que ça donne' . Bon, ok je dois faire des zffoets aussi " +
            "pour écrire bien, ça ke ser fera pas tour seul mais ça va pas mal en soi"
        val meant = "Ok je tape au hasard histoire de voir ce que ça donne. Bon, ok je dois faire des efforts aussi " +
            "pour écrire bien, ça ne se fera pas tout seul mais ça va pas mal en soi"
        assertEquals(meant, type(typed))
    }

    @Test fun aGluedTwoLetterWordWithAKeyBeside() {
        // « n » for the space, then « au » with z for a (z beside a).
        assertEquals("tape au", fr.guessed("tapenzu", "je").sure)
        assertEquals("je tape au hasard", type("je tapenzu hasard"))
        // A single word, or one far likelier, stays the reading: no split there.
        for (w in listOf("bonjoir", "comnent", "maintebant", "sion", "venze", "prenzs", "moinz")) assertFalse(w, ' ' in (fr.guessed(w).sure ?: ""))
        assertEquals("tenez ", type("tenez "))
        assertEquals("prenez ", type("prenez "))
    }

    @Test fun aStrayApostropheAtAWordsEnd() {
        assertEquals("ça donne. Bon", type("ça donne' . Bon"))
        assertEquals("ça donne Bon", type("ça donne' Bon"))
        assertEquals("ça donne.", type("ça donne ."))
        assertEquals("ça donne, et", type("ça donne , et"))
        // Real elisions keep their apostrophe; a mark after a number or a mark keeps its space.
        for (s in listOf("l' ", "qu' ", "jusqu' ", "aujourd' ", "il y a 3 .", "ok ! .", "il dit 'bonjour' ", "le mot 'tout le monde' ")) assertEquals(s, type(s))
        assertNull(fixed("ça donne'", kept = "donne'")) // put back with ⌫
    }

    @Test fun twoKeysBesideInALongWord() {
        assertEquals("efforts", fr.guessed("zffoets", "des").sure)
        assertEquals("des efforts aussi", type("des zffoets aussi"))
        // Real words stay.
        for (w in listOf("efforts", "effets", "offerts")) assertNull(w, fr.guessed(w).sure)
    }

    @Test fun neBeforeAVerbWithPasAfter() {
        assertEquals("ça ne se fera pas", type("ça ke ser fera pas"))
        assertEquals("il ne viendra pas", type("il ke viendra pas"))
        // Without « pas » after, or a word already: left as typed.
        assertEquals("ça ke fera ", type("ça ke fera "))
        assertEquals("il se fera pas", type("il se fera pas"))
    }

    @Test fun toutSeul() {
        assertEquals("pas tout seul", type("pas tour seul"))
        assertEquals("Tout seul", type("Tour seul"))
        // « tour » elsewhere stays: a word.
        for (s in listOf("un tour ", "le tour de France ", "à mon tour ", "un tour seul ")) assertEquals(s, type(s))
    }

    @Test fun shortAndLastLetterSlips() {
        assertEquals("comment ", type("cment "))
        assertEquals("texte ", type("textz "))
        // « ic » could be il, ici…: left as typed.
        assertEquals("ic ", type("ic "))
    }
}
