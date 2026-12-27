package com.ostify.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest

class SpotifyApiTest {
    private fun api(transport: HttpTransport) =
        SpotifyApi(SpotifyAuth(transport, MemoryTokenStore(Tokens("tok", "ref", Long.MAX_VALUE))), transport)

    private fun error(status: Int, reason: String) =
        HttpResponse(status, """{"error":{"status":$status,"message":"m","reason":"$reason"}}""")

    @Test
    fun `parses playback state`() = runTest {
        val body = """{"is_playing":true,"progress_ms":5,"context":{"uri":"spotify:playlist:p"},
            "device":{"id":"d","name":"Thor","type":"Smartphone","is_active":true},
            "item":{"uri":"spotify:track:t","name":"Song","duration_ms":10,
            "artists":[{"name":"A"},{"name":"B"}],"album":{"images":[{"url":"https://img"}]}}}"""
        val state = api(FakeTransport(HttpResponse(200, body))).playbackState()!!
        assertEquals("A, B", state.track!!.artists)
        assertEquals("https://img", state.track!!.artworkUrl)
        assertEquals("Thor", state.device!!.name)
    }

    @Test
    fun `204 means nothing is playing`() = runTest {
        assertNull(api(FakeTransport(HttpResponse(204, ""))).playbackState())
    }

    @Test
    fun `reads both playlist count field names and follows pages`() = runTest {
        val transport = FakeTransport(
            HttpResponse(200, """{"items":[{"uri":"spotify:playlist:a","name":"A","items":{"total":3}}],"next":"more"}"""),
            HttpResponse(200, """{"items":[{"uri":"spotify:playlist:b","name":"B","tracks":{"total":4}},null],"next":null}"""),
        )
        assertEquals(listOf(3, 4), api(transport).playlists().map { it.trackCount })
    }

    @Test
    fun `playlist and track use different play bodies`() = runTest {
        val transport = FakeTransport(HttpResponse(204, ""), HttpResponse(204, ""))
        val api = api(transport)
        api.play(SpotifyUri.parse("spotify:playlist:p")!!, "dev")
        api.play(SpotifyUri.parse("spotify:track:t")!!)
        assertEquals("""{"context_uri":"spotify:playlist:p"}""", transport.requests[0].body)
        assertEquals("""{"uris":["spotify:track:t"]}""", transport.requests[1].body)
        assertEquals("https://api.spotify.com/v1/me/player/play?device_id=dev", transport.requests[0].url)
    }

    @Test
    fun `401 refreshes and retries once`() = runTest {
        val transport = FakeTransport(
            HttpResponse(401, ""),
            HttpResponse(200, """{"access_token":"fresh","expires_in":3600}"""),
            HttpResponse(204, ""),
        )
        api(transport).pause()
        assertEquals("Bearer fresh", transport.requests.last().headers["Authorization"])
    }

    @Test
    fun `maps restrictions to specific errors`() = runTest {
        assertFailsWith<SpotifyError.PremiumRequired> {
            api(FakeTransport(error(403, "PREMIUM_REQUIRED"))).pause()
        }
        assertFailsWith<SpotifyError.NoActiveDevice> {
            api(FakeTransport(error(404, "NO_ACTIVE_DEVICE"))).pause()
        }
        assertFailsWith<SpotifyError.QuotaExceeded> {
            api(FakeTransport(error(429, "QUOTA_EXCEEDED"))).pause()
        }
        val limited = assertFailsWith<SpotifyError.RateLimited> {
            api(FakeTransport(HttpResponse(429, "", 7))).pause()
        }
        assertEquals(7, limited.retryAfterSeconds)
    }

    @Test
    fun `parses uris and links`() {
        assertEquals("spotify:playlist:ab1", SpotifyUri.parse("https://open.spotify.com/intl-de/playlist/ab1?si=x")!!.value)
        assertEquals("spotify:track:ab1", SpotifyUri.parse(" spotify:track:ab1 ")!!.value)
        assertNull(SpotifyUri.parse("https://evil.example/playlist/ab1"))
    }
}
