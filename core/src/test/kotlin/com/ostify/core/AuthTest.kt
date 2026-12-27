package com.ostify.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

private const val TOKEN_REPLY = """{"access_token":"new","refresh_token":"r2","expires_in":3600}"""

class AuthTest {
    @Test
    fun `challenge matches the RFC 7636 example`() {
        assertEquals(
            "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
            Pkce.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"),
        )
    }

    @Test
    fun `callback is exchanged with the stored verifier`() = runTest {
        val store = MemoryTokenStore()
        val transport = FakeTransport(HttpResponse(200, TOKEN_REPLY))
        val auth = SpotifyAuth(transport, store, now = { 0 })
        val url = auth.authorizationUrl("abc")
        val pending = store.pending()!!
        assertTrue("code_challenge=${Pkce.challenge(pending.verifier)}" in url)

        auth.completeAuthorization("ostify://spotify-callback?code=xyz&state=${pending.state}")

        assertTrue("code_verifier=${pending.verifier}" in transport.requests.single().body!!)
        assertEquals(Tokens("new", "r2", 3_600_000), store.tokens())
        assertNull(store.pending())
    }

    @Test
    fun `forged state is rejected without a token request`() = runTest {
        val transport = FakeTransport()
        val auth = SpotifyAuth(transport, MemoryTokenStore())
        auth.authorizationUrl("abc")
        assertFailsWith<SpotifyError.AuthFailed> {
            auth.completeAuthorization("ostify://spotify-callback?code=xyz&state=forged")
        }
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun `expired token is refreshed and the old refresh token is kept if none returns`() = runTest {
        val store = MemoryTokenStore(Tokens("old", "r1", 0))
        val transport = FakeTransport(HttpResponse(200, """{"access_token":"new","expires_in":60}"""))
        assertEquals("new", SpotifyAuth(transport, store, now = { 1000 }).accessToken())
        assertEquals("r1", store.tokens()!!.refreshToken)
    }

    @Test
    fun `revoked refresh token disconnects`() = runTest {
        val store = MemoryTokenStore(Tokens("old", "r1", 0))
        val auth = SpotifyAuth(FakeTransport(HttpResponse(400, """{"error":"invalid_grant"}""")), store)
        assertFailsWith<SpotifyError.ReauthRequired> { auth.accessToken() }
        assertFalse(auth.isConnected)
    }

    @Test
    fun `secrets are not printed`() {
        val text = "${Tokens("sec1", "sec2", 1)} ${HttpRequest("GET", "https://x/y?code=sec3", mapOf("a" to "sec4"), "sec5")}"
        assertFalse("sec" in text)
    }
}
