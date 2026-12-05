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

    @Test
    fun signingInLeavesTheSmallWindow() {
        assertTrue(ClaudeBubble.signIn("https", "claude.ai", "/login"))
        assertTrue(ClaudeBubble.signIn("https", "claude.ai", "/magic-link"))
        assertTrue(ClaudeBubble.signIn("https", "accounts.google.com", "/v3/signin/challenge"))
        assertTrue(ClaudeBubble.signIn("https", "appleid.apple.com", "/auth/authorize"))
        assertFalse(ClaudeBubble.signIn("https", "claude.ai", "/new"))
        assertFalse(ClaudeBubble.signIn("https", "claude.ai", "/chat/abc"))
        assertFalse(ClaudeBubble.signIn("http", "accounts.google.com", "/"))
    }

    @Test
    fun signedInOnceBackOnAConversation() {
        assertTrue(ClaudeBubble.signedIn("https", "claude.ai", "/new"))
        assertTrue(ClaudeBubble.signedIn("https", "claude.ai", "/code"))
        assertFalse(ClaudeBubble.signedIn("https", "claude.ai", "/login"))
        assertFalse(ClaudeBubble.signedIn("https", "claude.ai", "/api/auth/callback"))
        assertFalse(ClaudeBubble.signedIn("https", "accounts.google.com", "/"))
    }

    @Test
    fun theSessionIsTheSessionKeyCookie() {
        assertTrue(ClaudeBubble.hasSession("a=1; sessionKey=sk-xyz; b=2"))
        assertFalse(ClaudeBubble.hasSession("a=1; activitySessionId=2"))
        assertFalse(ClaudeBubble.hasSession(null))
        assertTrue(ClaudeBubble.cookieNames("a=1; sessionKey=secret").none { it.contains("secret") })
    }
}
