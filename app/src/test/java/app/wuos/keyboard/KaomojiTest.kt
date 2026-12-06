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
          "suggested": 8,
          "begun": { "signs": ["(", "^", "=", "ʕ", "ฅ"], "kaomoji": ["(◕‿◕)", "(╥﹏╥)", "(^_^)", "(=^･ω･^=)", "ʕ•ᴥ•ʔ", "ฅ^•ﻌ•^ฅ"] },
          "cybwuji": [
            { "who": "miko", "name": "Miko", "gestures": [ { "id": "bisou", "name": "Bisou", "words": ["bisou"], "code": "✦miko.bisou" }, { "id": "dodo", "name": "Dodo", "words": ["dodo"], "code": "✦miko.dodo" } ] },
            { "who": "bad id!", "gestures": [ { "id": "bisou", "words": ["bisou"], "code": "✦bad id!.bisou" } ] },
            { "who": "zoe", "gestures": [ { "id": "bisou", "words": ["bisou"], "code": "✦autre.chose" } ] }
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
        assertEquals(listOf("✦miko.bisou"), o.choices) // a bad name, or a code not its own: left out
        assertFalse(o.spaced("✦miko.bisou"))
        // Both: the kaomoji first, then the codes.
        assertEquals(listOf("(－_－) zzZ", "✦miko.dodo"), Kaomoji.offer(data, "dodo", true)!!.choices)
    }

    @Test fun theCopyInTheApkReads() {
        val text = java.io.File("src/main/assets/kaomoji.json").readText()
        val d = Kaomoji.parse(text)!!
        assertEquals(27, d.moods.size)
        assertEquals(8, d.suggested)
        assertTrue("(" in d.signs)
        assertEquals("(づ｡◕‿‿◕｡)づ", Kaomoji.offer(d, "un câlin", false)!!.choices.first())
        assertTrue(Kaomoji.offer(d, "bisou", true)!!.choices.any { it == "✦miko.bisou" })
        assertTrue("MIT" in text)
    }

    @Test fun notTheExport() {
        assertNull(Kaomoji.parse("{\"format\": 2}"))
        assertNull(Kaomoji.parse("hello"))
    }
}

class LearnedAbsorbTest {
    @Test fun nothingLostOnEitherSide() {
        val mine = Learned.read("w\tAnya\t3\nw\tbisou\t2\np\tje t'aime\t4\n")
        val theirs = Learned.read("w\tbisou\t5\nw\tMiko\t2\np\tbonne nuit\t3\n")
        mine.absorb(theirs)
        val text = mine.write()
        assertTrue("w\tAnya\t3" in text)
        assertTrue("w\tbisou\t5" in text) // the higher count kept
        assertTrue("w\tMiko\t2" in text)
        assertTrue("p\tje t'aime\t4" in text && "p\tbonne nuit\t3" in text)
    }
}
