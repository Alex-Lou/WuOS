package app.wuos.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DrawingsTest {
    @Test fun onlyAdobeAndTheSignInsOverHttps() {
        assertTrue(Drawings.allowedHost("https", "creativecloud.adobe.com"))
        assertTrue(Drawings.allowedHost("https", "appleid.apple.com"))
        assertTrue(Drawings.allowedHost("https", "adobe.com"))
        assertFalse(Drawings.allowedHost("http", "creativecloud.adobe.com"))
        assertFalse(Drawings.allowedHost("https", "evil-adobe.com"))
        assertFalse(Drawings.allowedHost("https", "adobe.com.evil.net"))
        assertFalse(Drawings.allowedHost("intent", null))
    }

    @Test fun aNameCannotBreakOutOfTheScript() {
        val s = Drawings.blobScript("blob:https://x/1", "a'); alert('x", "image/png")
        assertTrue("'a\\'); alert(\\'x'" in s)
    }
}
