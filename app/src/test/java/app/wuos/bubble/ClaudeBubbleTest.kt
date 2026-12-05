package app.wuos.bubble

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClaudeBubbleTest {
    @Test
    fun onlyClaudeAndItsSignInStayInTheBubble() {
        assertTrue(ClaudeBubble.allowedHost("https", "claude.ai"))
        assertTrue(ClaudeBubble.allowedHost("https", "www.anthropic.com"))
        assertTrue(ClaudeBubble.allowedHost("https", "accounts.google.com"))
        assertFalse(ClaudeBubble.allowedHost("http", "claude.ai"))
        assertFalse(ClaudeBubble.allowedHost("https", "evilclaude.ai"))
        assertFalse(ClaudeBubble.allowedHost("https", "claude.ai.evil.com"))
        assertFalse(ClaudeBubble.allowedHost("https", null))
    }

    @Test
    fun onlyAConversationIsKeptForNextTime() {
        assertTrue(ClaudeBubble.worthKeeping("https", "claude.ai"))
        assertFalse(ClaudeBubble.worthKeeping("https", "accounts.google.com"))
        assertFalse(ClaudeBubble.worthKeeping("http", "claude.ai"))
    }
}
