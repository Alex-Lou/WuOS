package app.wuos.bubble

import org.junit.Assert.assertEquals
import org.junit.Test

class AsChromeTest {
    @Test
    fun theWebViewMarksLeaveTheUserAgent() {
        val wv = "Mozilla/5.0 (Linux; Android 14; 23078PND5G Build/UP1A.231005.007; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/158.0.8127.92 Mobile Safari/537.36"
        assertEquals("Mozilla/5.0 (Linux; Android 14; 23078PND5G Build/UP1A.231005.007) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/158.0.8127.92 Mobile Safari/537.36", AsChrome.agent(wv))
    }

    @Test
    fun androidWebViewIsGivenAsChrome() {
        val given = listOf(AsChrome.Brand("Not)A;Brand", "8", "8.0.0.0"), AsChrome.Brand("Chromium", "158", "158.0.8127.92"), AsChrome.Brand("Android WebView", "158", "158.0.8127.92"))
        assertEquals(listOf("Not)A;Brand", "Chromium", "Google Chrome"), AsChrome.brands(given).map { it.name })
        val chrome = listOf(AsChrome.Brand("Chromium", "158", "1"))
        assertEquals(chrome, AsChrome.brands(chrome))
    }
}
