package app.wuos.camera

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CodesTest {
    @Test fun wifiWithEscapes() {
        val w = Code.wifi("""WIFI:T:WPA;S:Chez\;Moi;P:pa\\ss\:\,w\"rd;H:true;;""")!!
        assertEquals("Chez;Moi", w.ssid)
        assertEquals("""pa\ss:,w"rd""", w.password)
        assertEquals(Code.Security.WPA, w.security)
        assertTrue(w.hidden)
    }

    @Test fun wifiFieldsInAnyOrderAndQuoted() {
        val w = Code.wifi("""WIFI:S:"Maison";P:"secret123";T:WEP;;""")!!
        assertEquals("Maison", w.ssid)
        assertEquals("secret123", w.password)
        assertEquals(Code.Security.WEP, w.security)
        assertEquals(false, w.hidden)
    }

    @Test fun wifiOpenAndBroken() {
        assertEquals(Code.Security.OPEN, Code.wifi("WIFI:T:nopass;S:Gare;;")!!.security)
        assertEquals("", Code.wifi("WIFI:T:nopass;S:Gare;P:x;;")!!.password)
        assertEquals(Code.Security.OPEN, Code.wifi("WIFI:S:Café;;")!!.security)
        assertNull(Code.wifi("WIFI:T:WPA;P:abc;;")) // no network name
        assertNull(Code.wifi("hello"))
    }

    @Test fun classification() {
        assertEquals(Code.Url("https://memocat.fr/a?b=1"), Code.of("  https://memocat.fr/a?b=1 "))
        assertEquals(Code.Url("HTTP://X.FR"), Code.of("HTTP://X.FR"))
        assertEquals(Code.Url("https://www.wuos.fr"), Code.of("www.wuos.fr"))
        assertTrue(Code.of("wifi:T:WPA;S:Box;P:12345678;;") is Code.Wifi)
        // Never a link: other schemes, spaces, broken Wi-Fi codes.
        assertEquals(Code.Text("intent://x#Intent;end"), Code.of("intent://x#Intent;end"))
        assertEquals(Code.Text("javascript:alert(1)"), Code.of("javascript:alert(1)"))
        assertEquals(Code.Text("https://a.fr et plus"), Code.of("https://a.fr et plus"))
        assertEquals(Code.Text("WIFI:P:x;;"), Code.of("WIFI:P:x;;"))
        assertEquals(Code.Text("3017620422003"), Code.of("3017620422003"))
    }

    @Test fun cornersStartInside() {
        assertArrayEquals(floatArrayOf(100f, 200f, 900f, 200f, 900f, 1800f, 100f, 1800f), Corners.start(1000f, 2000f), 0.001f)
        assertArrayEquals(floatArrayOf(0f, 0f, 10f, 0f, 10f, 20f, 0f, 20f), Corners.start(10f, 20f, margin = 0f), 0.001f)
    }

    @Test fun cornersToPage() {
        // A slanted quad: the page takes its longest edges.
        val c = floatArrayOf(10f, 10f, 310f, 20f, 300f, 420f, 0f, 400f)
        val (w, h) = Corners.size(c)
        assertEquals(Math.round(Math.hypot(300.0, 20.0)).toInt(), w) // bottom edge 300,20 is the longest across
        assertEquals(Math.round(Math.hypot(10.0, 400.0)).toInt(), h)
        // Too big: same shape, long side capped.
        assertEquals(1200 to 600, Corners.size(floatArrayOf(0f, 0f, 4000f, 0f, 4000f, 2000f, 0f, 2000f), max = 1200))
        // Each corner goes to the page's own corner, in setPolyToPoly's order.
        assertArrayEquals(floatArrayOf(0f, 0f, 30f, 0f, 30f, 40f, 0f, 40f), Corners.target(30, 40), 0f)
    }

    @Test fun cornersDragAndPick() {
        val c = Corners.start(100f, 100f)
        assertEquals(2, Corners.nearest(c, 85f, 88f, reach = 10f))
        assertEquals(-1, Corners.nearest(c, 50f, 50f, reach = 10f))
        val moved = Corners.moved(c, 1, 150f, -5f, 100f, 100f)
        assertEquals(100f, moved[2]); assertEquals(0f, moved[3])
        assertEquals(90f, c[2]) // the original is untouched
    }

    @Test fun documentLookKeepsMidGreyNearlyAndWhitensPaper() {
        val m = Corners.documentLook()
        fun out(v: Float) = (m[0] * v + m[4]).coerceIn(0f, 255f)
        assertEquals(255f, out(220f), 0.001f) // light paper goes white
        assertTrue(out(40f) < 40f) // ink gets darker
    }
}
