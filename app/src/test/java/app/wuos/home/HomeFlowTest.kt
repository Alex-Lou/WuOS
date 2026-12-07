package app.wuos.home

import app.wuos.home.HomeFlow.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeFlowTest {
    @Test fun nothingSavedIsTheHomeAsBefore() {
        assertEquals(HomeFlow.DEFAULT, HomeFlow.order(emptyList()))
    }

    @Test fun aNewWidgetFindsItsPlaceInHerOrder() {
        val saved = listOf(HomeFlow.FAVORITES, HomeFlow.WORD, HomeFlow.FREQUENT, HomeFlow.FREE, HomeFlow.SHELVES, "w:gone")
        val o = HomeFlow.order(saved)
        assertEquals(HomeFlow.DEFAULT.size, o.size)
        assertTrue(o.indexOf(HomeFlow.WORD) > o.indexOf(HomeFlow.FAVORITES)) // her choice kept
        assertEquals(0, o.indexOf(HomeFlow.WEATHER)) // the new one at its place
    }

    @Test fun aWidgetMovesBetweenSections() {
        // [to] is an index in the result: right after the favourites (once the weather has left the top)
        val o = HomeFlow.move(HomeFlow.DEFAULT, HomeFlow.WEATHER, HomeFlow.DEFAULT.indexOf(HomeFlow.FAVORITES))
        assertEquals(HomeFlow.FAVORITES, o[o.indexOf(HomeFlow.WEATHER) - 1])
        assertEquals(HomeFlow.DEFAULT.size, o.size)
    }

    @Test fun sizesSnapAndStayInTheirLadder() {
        assertEquals(Size.WIDE, HomeFlow.sizeOf(emptyMap(), HomeFlow.WEATHER))
        assertEquals(Size.BIG, HomeFlow.resized(HomeFlow.WEATHER, Size.WIDE, +1))
        assertEquals(Size.BIG, HomeFlow.resized(HomeFlow.WEATHER, Size.BIG, +1))
        assertEquals(Size.SMALL, HomeFlow.resized(HomeFlow.WEATHER, Size.WIDE, -1))
        assertEquals(Size.WIDE, HomeFlow.resized(HomeFlow.SECURITY, Size.WIDE, +1)) // one size only
        assertEquals(Size.SMALL, HomeFlow.sizeOf(mapOf(HomeFlow.ALARM to "BIG"), HomeFlow.ALARM)) // not one it takes
    }

    @Test fun twoSmallOnesShareARow() {
        val order = listOf(HomeFlow.ALARM, HomeFlow.STORAGE, HomeFlow.WORD, HomeFlow.WEATHER, HomeFlow.FAVORITES)
        val size = { id: String -> if (id == HomeFlow.WEATHER) Size.SMALL else HomeFlow.sizeOf(emptyMap(), id) }
        val rows = HomeFlow.rows(order, { it != HomeFlow.WORD }, size)
        assertEquals(listOf(listOf(HomeFlow.ALARM, HomeFlow.STORAGE), listOf(HomeFlow.WEATHER), listOf(HomeFlow.FAVORITES)), rows)
    }
}
