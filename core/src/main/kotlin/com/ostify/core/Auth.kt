package com.ostify.core

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class Tokens(val accessToken: String, val refreshToken: String, val expiresAtMillis: Long) {
    override fun toString() = "Tokens(redacted)"
}

/** One sign-in attempt. Must survive process death while the browser is in front. */
data class PendingAuth(val verifier: String, val state: String, val clientId: String) {
    override fun toString() = "PendingAuth(redacted)"
}

interface TokenStore {
    fun tokens(): Tokens?
    fun saveTokens(tokens: Tokens?)
    fun pending(): PendingAuth?
    fun savePending(pending: PendingAuth?)
    fun clientId(): String?
    fun saveClientId(clientId: String)
}

object Pkce {
    private val random = SecureRandom()
    private val encoder = Base64.getUrlEncoder().withoutPadding()

    fun randomString(bytes: Int = 64): String = encoder.encodeToString(ByteArray(bytes).also(random::nextBytes))

    fun challenge(verifier: String): String =
        encoder.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))
}

internal fun formEncode(params: Map<String, String>): String =
    params.entries.joinToString("&") { "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}" }

/** Authorization Code with PKCE. No client secret exists anywhere in the app. */
class SpotifyAuth(
    private val transport: HttpTransport,
    private val store: TokenStore,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val refreshLock = Mutex()

    val isConnected: Boolean get() = store.tokens() != null

    fun authorizationUrl(clientId: String): String {
        require(clientId.isNotBlank()) { "Client ID is empty" }
        val pending = PendingAuth(Pkce.randomString(), Pkce.randomString(16), clientId.trim())
        store.saveClientId(pending.clientId)
        store.savePending(pending)
        return "$AUTHORIZE_URL?" + formEncode(
            mapOf(
                "client_id" to pending.clientId,
                "response_type" to "code",
                "redirect_uri" to REDIRECT_URI,
                "scope" to SCOPES.joinToString(" "),
                "state" to pending.state,
                "code_challenge_method" to "S256",
                "code_challenge" to Pkce.challenge(pending.verifier),
            ),
        )
    }

    suspend fun completeAuthorization(callback: String) {
        val pending = store.pending() ?: throw SpotifyError.AuthFailed("no sign-in was in progress")
        val params = queryParams(callback)
        // Checked before anything else: any app can fire our custom scheme.
        if (params["state"] != pending.state) throw SpotifyError.AuthFailed("state did not match")
        params["error"]?.let {
            store.savePending(null)
            throw SpotifyError.AuthFailed(it)
        }
        val code = params["code"] ?: throw SpotifyError.AuthFailed("no authorization code")
        val tokens = requestTokens(
            mapOf(
                "grant_type" to "authorization_code",
                "code" to code,
                "redirect_uri" to REDIRECT_URI,
                "client_id" to pending.clientId,
                "code_verifier" to pending.verifier,
            ),
            previousRefreshToken = null,
        )
        store.saveTokens(tokens)
        store.savePending(null)
    }

    /**
     * Returns a usable access token. Pass the token Spotify just rejected as [rejected]
     * to force a refresh, unless another caller already replaced it.
     */
    suspend fun accessToken(rejected: String? = null): String = refreshLock.withLock {
        val current = store.tokens() ?: throw SpotifyError.NotConnected()
        if (current.accessToken != rejected && now() < current.expiresAtMillis - EXPIRY_MARGIN_MS) {
            return@withLock current.accessToken
        }
        val clientId = store.clientId() ?: throw SpotifyError.NotConnected()
        val refreshed = requestTokens(
            mapOf("grant_type" to "refresh_token", "refresh_token" to current.refreshToken, "client_id" to clientId),
            previousRefreshToken = current.refreshToken,
        )
        store.saveTokens(refreshed)
        refreshed.accessToken
    }

    fun disconnect() {
        store.saveTokens(null)
        store.savePending(null)
    }

    private suspend fun requestTokens(form: Map<String, String>, previousRefreshToken: String?): Tokens {
        val response = transport.execute(
            HttpRequest(
                "POST",
                TOKEN_URL,
                mapOf("Content-Type" to "application/x-www-form-urlencoded"),
                formEncode(form),
            ),
        )
        val json = parseObject(response.body)
        if (response.status != 200) {
            val error = json?.string("error") ?: "HTTP ${response.status}"
            if (previousRefreshToken != null && error == "invalid_grant") {
                store.saveTokens(null)
                throw SpotifyError.ReauthRequired()
            }
            if (response.status == 429) throw SpotifyError.RateLimited(response.retryAfterSeconds ?: 1)
            throw SpotifyError.AuthFailed(error)
        }
        val access = json?.string("access_token") ?: throw SpotifyError.AuthFailed("no access token in reply")
        val refresh = json.string("refresh_token") ?: previousRefreshToken
            ?: throw SpotifyError.AuthFailed("no refresh token in reply")
        return Tokens(access, refresh, now() + (json.long("expires_in") ?: 3600) * 1000)
    }

    companion object {
        const val REDIRECT_URI = "ostify://spotify-callback"
        private const val AUTHORIZE_URL = "https://accounts.spotify.com/authorize"
        private const val TOKEN_URL = "https://accounts.spotify.com/api/token"
        private const val EXPIRY_MARGIN_MS = 60_000L
        val SCOPES = listOf(
            "user-read-playback-state",
            "user-modify-playback-state",
            "playlist-read-private",
            "playlist-read-collaborative",
        )

        private fun queryParams(url: String): Map<String, String> {
            val uri = try {
                URI(url)
            } catch (e: java.net.URISyntaxException) {
                throw SpotifyError.AuthFailed("malformed redirect")
            }
            if ("${uri.scheme}://${uri.host}" != REDIRECT_URI) throw SpotifyError.AuthFailed("unexpected redirect")
            return uri.rawQuery.orEmpty().split('&').filter { '=' in it }.associate {
                it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8")
            }
        }
    }
}
