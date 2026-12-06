package app.wuos.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KaomojiTest {
    private val json = """
        {
          "format": 1, "version": "test", "notice": "MIT",
          "moods": [
            { "id": "hug", "name": "Câlin", "words": ["câlin", "calin"], "kaomoji": ["(づ｡◕‿‿◕｡)づ", "a", "b", "c", "d", "e", "f", "g", "h", "i"] },
            { "id": "sleep", "name": "Dodo", "words": ["dodo"], "kaomoji": ["(－_－) zzZ"] }
          ],
          "begun": ["(◕‿◕)", "(╥﹏╥)", "(^_^)", "(=^･ω･^=)", "ʕ•ᴥ•ʔ", "ฅ^•ﻌ•^ฅ"],
          "cybwuji": [
            { "who": "miko", "name": "Miko", "gestures": [ { "id": "bisou", "name": "Bisou", "words": ["bisou"] }, { "id": "dodo", "name": "Dodo", "words": ["dodo"] } ] },
            { "who": "bad id!", "gestures": [ { "id": "bisou", "words": ["bisou"] } ] }
          ]
        }
    """.trimIndent()
    private val data = Kaomoji.parse(json)!!

    @Test fun aMoodsWordOffersItsFirstEight() {
        val o = Kaomoji.offer(data, "un gros câlin", cybwuji = false)!!
        assertEquals("câlin", o.typed)
        assertEquals(8, o.choices.size)
        assertEquals("(づ｡◕‿‿◕｡)づ", o.choices.first())
        assertTrue(o.spaced(o.choices.first()))
    }

    @Test fun accentsCountCaseDoesNot() {
        assertEquals("Calin", Kaomoji.offer(data, "Calin", false)!!.typed) // what is replaced is what was typed
        assertNull(Kaomoji.offer(data, "câli", false)) // exactly the word, nothing begun
        assertNull(Kaomoji.offer(data, "calins", false))
    }

    @Test fun aSignAloneOffersTheFacesBegun() {
        assertEquals(Kaomoji.Offer("(", data.begun), Kaomoji.offer(data, "(", false))
        assertEquals("ʕ", Kaomoji.offer(data, "salut ʕ", false)!!.typed)
        assertNull(Kaomoji.offer(data, "mot(", false)) // inside a word: not a face begun
    }

    @Test fun cybwujiOnlyWhereAllowedAndWithoutSpace() {
        assertNull(Kaomoji.offer(data, "bisou", cybwuji = false))
        val o = Kaomoji.offer(data, "bisou", cybwuji = true)!!
        assertEquals(listOf("✦miko.bisou"), o.choices) // the badly named character is left out
        assertFalse(o.spaced("✦miko.bisou"))
        // Both: the kaomoji first, then the codes.
        assertEquals(listOf("(－_－) zzZ", "✦miko.dodo"), Kaomoji.offer(data, "dodo", true)!!.choices)
    }

    @Test fun notTheExport() {
        assertNull(Kaomoji.parse("{\"format\": 2}"))
        assertNull(Kaomoji.parse("hello"))
    }
}
