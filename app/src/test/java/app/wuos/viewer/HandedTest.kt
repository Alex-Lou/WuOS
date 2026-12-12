package app.wuos.viewer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HandedTest {
    private fun links(n: Int) = (0 until n).map { "content://app.foldup.files/phone/DCIM/$it.jpg" }
    private fun paths(n: Int) = (0 until n).map { "/storage/emulated/0/DCIM/$it.jpg" }

    @Test fun foldUpsListStartsOnTheOneTouched() {
        val o = Handed.build(links(5), paths(5), 3)
        assertEquals(5, o.items.size)
        assertEquals(3, o.start)
        assertEquals("/storage/emulated/0/DCIM/3.jpg", o.items[o.start].path)
        assertEquals(links(5)[3], o.items[o.start].uri)
    }

    @Test fun anIndexOutOfTheListStaysInside() {
        assertEquals(4, Handed.build(links(5), null, 99).start)
        assertEquals(0, Handed.build(links(5), null, -2).start)
    }

    @Test fun pathsOnlyWhenOnePerLink() {
        assertTrue(Handed.build(links(3), paths(2), 0).items.all { it.path == null })
        assertTrue(Handed.build(links(3), listOf("/a.jpg", null, "/c.jpg"), 0).items.all { it.path == null })
        assertTrue(Handed.build(links(3), listOf("/a.jpg", "b.jpg", "/c.jpg"), 0).items.all { it.path == null })
        assertTrue(Handed.build(links(2), listOf("/a.jpg", "/x/../etc/b.jpg"), 0).items.all { it.path == null })
        assertTrue(Handed.build(links(3), paths(3), 0).items.all { it.path != null })
    }

    @Test fun blanksRepeatsAndOtherLinksLeftOutTheTouchedOneKept() {
        val uris = listOf("content://a/1", null, "https://evil/2", "content://a/1", "content://a/3", "file:///sdcard/4.png")
        val o = Handed.build(uris, null, 4)
        assertEquals(listOf("content://a/1", "content://a/3", "file:///sdcard/4.png"), o.items.map { it.uri })
        assertEquals("content://a/3", o.items[o.start].uri)
    }

    @Test fun nothingReadableGivesNothing() {
        val o = Handed.build(listOf(null, "", "http://x/y.jpg"), null, 0)
        assertTrue(o.items.isEmpty())
        assertEquals(0, o.start)
    }

    @Test fun aLongListIsCutAroundTheTouchedOne() {
        val o = Handed.build(links(3000), paths(3000), 2000, max = 1000)
        assertEquals(1000, o.items.size)
        assertEquals(links(3000)[2000], o.items[o.start].uri)
        assertEquals("/storage/emulated/0/DCIM/2000.jpg", o.items[o.start].path)
        assertEquals(500, o.start)
        // Near an end: the window slides, still full.
        val first = Handed.build(links(3000), null, 10, max = 1000)
        assertEquals(1000, first.items.size)
        assertEquals(10, first.start)
        val last = Handed.build(links(3000), null, 2999, max = 1000)
        assertEquals(999, last.start)
        assertEquals(links(3000).last(), last.items.last().uri)
    }

    @Test fun theAnswerListsTheDeletedPathsInOrder() {
        val o = Handed.build(links(4), paths(4), 0)
        val deleted = listOf(links(4)[2], links(4)[0], "content://elsewhere/9")
        assertEquals(listOf("/storage/emulated/0/DCIM/0.jpg", "/storage/emulated/0/DCIM/2.jpg"), Handed.toDelete(o.items, deleted))
        assertTrue(Handed.toDelete(o.items, emptyList()).isEmpty())
    }

    @Test fun noPathNoDeletion() {
        val o = Handed.build(links(2), null, 0)
        assertTrue(Handed.toDelete(o.items, links(2)).isEmpty())
    }

    @Test fun onlyContentAndFileLinksAreRead() {
        assertTrue(Handed.readable("content://app.foldup.files/x.jpg"))
        assertTrue(Handed.readable("file:///storage/emulated/0/x.jpg"))
        assertFalse(Handed.readable("http://example.com/x.jpg"))
        assertFalse(Handed.readable("android.resource://app/1"))
    }

    @Test fun exifDates() {
        val t = Facts.exifDate("2024:07:14 18:30:05")
        val back = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.ROOT).format(java.util.Date(t!!))
        assertEquals("2024-07-14 18:30:05", back)
        assertNull(Facts.exifDate("0000:00:00 00:00:00"))
        assertNull(Facts.exifDate("hier"))
        assertNull(Facts.exifDate(null))
        assertNull(Facts.exifDate("2024:13:45 99:00:00"))
    }
}
