package app.wuos.home

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class PrefsTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test fun anAppWithoutItsOwnBubbleTakesTheCommonOne() {
        val common = Prefs.Bubble(Prefs.Shape.PAW, 0xFFFF7D96)
        val own = Prefs.Bubble(Prefs.Shape.HEART, null)
        val prefs = Prefs(bubble = common, bubbles = mapOf("a" to own))
        assertEquals(own, prefs.bubbleOf("a"))
        assertEquals(common, prefs.bubbleOf("b"))
    }

    @Test fun settingsSavedBeforePersonnaliserKeepTheirChoicesAndTakeTheNewDefaults() {
        val old = json.decodeFromString(Prefs.serializer(), """{"theme":"CYBWU","bigIcons":true}""")
        assertEquals(Prefs.Theme.CYBWU, old.theme)
        assertEquals(Prefs.Shape.NATURAL, old.bubbleOf("any").shape)
        // The new defaults: the round font, no word of the day, no storage.
        assertEquals(Prefs.FontChoice.ROUND, old.font)
        assertEquals(false, old.showWord)
        assertEquals(false, old.showStorage)
        assertEquals(Prefs.FontChoice.ROUND, old.digits)
        assertEquals(Prefs.Weight.BOLD, old.weight)
        assertEquals(Prefs.DialNumbers.NONE, old.dialNumbers)
        assertEquals(Prefs.TextSize.NORMAL, old.textSize)
        assertEquals(null, old.accent)
    }

    @Test fun aBubbleSurvivesSaving() {
        val prefs = Prefs(bubbles = mapOf("x" to Prefs.Bubble(Prefs.Shape.STAR, 0xFFF5D04C)), accent = 0xFF36C7FF)
        assertEquals(prefs, json.decodeFromString(Prefs.serializer(), json.encodeToString(Prefs.serializer(), prefs)))
    }

    @Test fun sectionsAreOpenUntilFoldedAndTheFoldIsKept() {
        val old = json.decodeFromString(Prefs.serializer(), """{"theme":"BRAISE","showFrequent":true}""")
        assertEquals(emptySet<String>(), old.folded) // Saved before the arrows: everything open.
        val folded = old.fold(Prefs.Folds.FAVORITES)
        assertEquals(setOf(Prefs.Folds.FAVORITES), folded.folded)
        assertEquals(folded, json.decodeFromString(Prefs.serializer(), json.encodeToString(Prefs.serializer(), folded)))
        assertEquals(old, folded.fold(Prefs.Folds.FAVORITES)) // The same arrow opens it again.
    }
}
