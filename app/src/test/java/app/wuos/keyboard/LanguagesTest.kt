package app.wuos.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class LanguagesTest {
    companion object {
        val languages: Languages by lazy { File("src/main/assets/${Languages.FILE}").bufferedReader().use { Languages.read(it) } }
    }

    /** The language told at the end of each word of [text], as the keyboard asks it (the last 48 letters). */
    private fun told(text: String): List<Spoken> {
        val words = text.split(" ")
        return words.indices.map { languages.of(words.take(it + 1).joinToString(" ").takeLast(48)) }
    }

    @Test fun frenchStaysFrenchWithOrWithoutAccents() {
        for (t in listOf(
            "Salut Anya, j'ai lance Wucine ce soir mais ca k a ps marche, du coup on reessaie demain vers 20h ?",
            "Bisous a tout a l heure", "tres bien merci et toi", "deja fait", "comme tu veux mon amour", "on mange quoi ce soir",
            "je bois du the", "wsh jsp mdr", "c'est trop cool ce film sur Netflix", "tu me manques", "la fin est nulle",
            "ok pas de souci je regarde le match", "si tu veux on se call plus tard",
        )) told(t).forEachIndexed { i, l -> assertEquals("« $t », word $i", Spoken.FRENCH, l) }
    }

    @Test fun spanishAndEnglishAreToldFromTheFirstWords() {
        for (t in listOf("hola que tal como estas", "te quiero mucho mi amor", "manana vamos a la playa", "tengo hambre pero no se donde esta la casa"))
            assertEquals("« $t » ${told(t)}", true, told(t).drop(2).all { it == Spoken.SPANISH })
        for (t in listOf("hello how are you doing today", "i want to watch the movie with you tonight", "the phone is not working"))
            assertEquals("« $t » ${told(t)}", true, told(t).drop(2).all { it == Spoken.ENGLISH })
        assertEquals(Spoken.SPANISH, languages.of("hola"))
        assertEquals(Spoken.ENGLISH, languages.of("the"))
    }

    @Test fun aLanguageChangedMidwayIsFollowed() {
        assertEquals(Spoken.SPANISH, languages.of("je rentre bientot te quiero mucho"))
        assertEquals(Spoken.ENGLISH, languages.of("je rentre bientot i love you so much"))
        assertEquals(Spoken.FRENCH, languages.of("te quiero mucho je rentre bientot"))
    }

    @Test fun nothingKnownIsFrench() {
        for (t in listOf("", " ", "123 :)", "wsh", "Ilya", "l t a")) assertEquals(t, Spoken.FRENCH, languages.of(t))
    }
}
