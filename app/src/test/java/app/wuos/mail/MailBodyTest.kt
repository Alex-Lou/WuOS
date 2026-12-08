package app.wuos.mail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MailBodyTest {
    private fun words(p: List<MailBody.Piece>) = p.filterIsInstance<MailBody.Words>()
    private fun data(p: List<MailBody.Piece>) = p.filterIsInstance<MailBody.Data>()

    @Test fun aShortMailIsOnePiece() {
        val text = "Bonjour\n\nÀ bientôt"
        assertEquals(listOf(MailBody.Words("p0", text)), MailBody.pieces(text))
    }

    @Test fun piecesStaySmallAndKeepEverything() {
        // Like the mail that crashed the launcher: far more than a screen can hold.
        val giant = "Une ligne de lettre d’information assez longue.\n".repeat(20_000).trim()
        val p = MailBody.pieces(giant)
        assertTrue(p.all { it is MailBody.Words })
        words(p).forEach {
            assertTrue(it.text.length <= MailBody.WORDS)
            assertTrue(it.text.count { c -> c == '\n' } < MailBody.LINES)
        }
        // Nothing lost: put back together, it is the mail.
        assertEquals(giant, words(p).joinToString("\n") { it.text })
        assertEquals(p.size, p.map { it.key }.toSet().size)
    }

    @Test fun oneHugeLineOfWordsIsCutAtSpaces() {
        val line = "mot ".repeat(5_000).trim()
        val p = words(MailBody.pieces(line, words = 100))
        assertTrue(p.size > 1)
        p.forEach { assertTrue(it.text.length <= 100); assertFalse(it.text.startsWith(" ")) }
        assertEquals(line.replace(" ", ""), p.joinToString("") { it.text.replace(" ", "") })
    }

    @Test fun piecesEndBetweenParagraphs() {
        val para = "Une phrase.\n".repeat(6) // 6 lines
        val text = (para + "\n").repeat(5).trim()
        val p = words(MailBody.pieces(text, lines = 10))
        // Each piece after the first starts on a paragraph's blank line.
        assertTrue(p.size > 1)
        p.drop(1).forEach { assertTrue(it.text.startsWith("\n")) }
        p.forEach { assertTrue(it.text.count { c -> c == '\n' } < 10) }
    }

    @Test fun aLongWordBecomesData() {
        val blob = "A".repeat(3_000)
        val p = MailBody.pieces("Voici la clé : $blob et voilà.")
        assertEquals(3, p.size)
        assertEquals("Voici la clé :", (p[0] as MailBody.Words).text)
        assertEquals(blob, (p[1] as MailBody.Data).text)
        assertFalse((p[1] as MailBody.Data).vault)
        assertEquals("et voilà.", (p[2] as MailBody.Words).text)
    }

    @Test fun wrappedDataLinesAreOneBlock() {
        val lines = List(60) { "QUJDREVGR0hJSktMTU5PUFFSU1RVVldYWVphYmNkZWZnaGlqa2xtbm9wcXJzdHV2" }
        val text = "Pièce jointe :\n\n" + lines.joinToString("\n") + "\n\nFin."
        val p = MailBody.pieces(text)
        assertEquals(1, data(p).size)
        assertEquals(lines.joinToString("\n"), data(p)[0].text)
        assertEquals("Fin.", words(p).last().text.trim())
    }

    @Test fun shortDataAndLinksStayText() {
        val text = "Lien : https://exemple.fr/" + "a".repeat(100) + "\n" + "abcdefghijklmnopqrstuvwxyz0123456789"
        assertTrue(data(MailBody.pieces(text)).isEmpty())
        val links = List(80) { "https://exemple.fr/une/page/assez/longue/$it" }.joinToString("\n")
        assertTrue(data(MailBody.pieces(links)).isEmpty())
    }

    @Test fun theVaultCopyIsRecognised() {
        // As MailCopy writes it: a short French text, then the sealed copy.
        val sealed = "WURS1:" + "QUJD".repeat(3_000)
        val mail = "Copie de secours de vos mots de passe WuOS, du 8 décembre 2026 à 10:00.\n" +
            "Elle est chiffrée : elle ne s'ouvre qu'avec votre code de secours, dans WuOS (Mots de passe › Restaurer).\n" +
            "Ne la supprimez pas : WuOS garde lui-même les trois plus récentes.\n\n" + sealed
        val p = MailBody.pieces(mail)
        assertEquals(2, p.size)
        assertTrue((p[0] as MailBody.Words).text.startsWith("Copie de secours"))
        val d = p[1] as MailBody.Data
        assertTrue(d.vault)
        assertEquals(sealed, d.text)
        // Also when a server wrapped it in lines.
        val wrapped = mail.substringBefore("WURS1:") + sealed.chunked(76).joinToString("\n")
        assertTrue(data(MailBody.pieces(wrapped)).single().vault)
    }

    @Test fun aGiantMailStopsAtTheCap() {
        val text = "ligne\n".repeat(1_000)
        val p = MailBody.pieces(text, cap = 600)
        val rest = p.last() as MailBody.Rest
        val shown = words(p).joinToString("\n") { it.text }
        assertTrue(shown.length <= 600)
        assertTrue(shown.endsWith("ligne")) // Cut at a line's end.
        assertEquals(text.length, shown.length + rest.left)
    }

    @Test fun slicesAndSize() {
        assertEquals(listOf("abc", "def", "g"), MailBody.slices("abcdefg", 3))
        assertEquals("12 Ko", MailBody.size(12 * 1024))
        assertEquals("1 Ko", MailBody.size(10))
        assertEquals("1,5 Mo", MailBody.size(1_572_864))
    }

    @Test fun nothingIsNothing() {
        assertTrue(MailBody.pieces("").all { it is MailBody.Words })
    }
}
