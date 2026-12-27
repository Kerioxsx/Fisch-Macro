package com.ostify.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** The playback operations the rest of the app depends on. */
interface PlayerControl {
    suspend fun playbackState(): PlaybackState?
    suspend fun devices(): List<Device>
    suspend fun play(target: SpotifyUri, deviceId: String? = null)
    suspend fun resume(deviceId: String? = null)
    suspend fun pause()
}

/** Control and metadata only: the Web API never exposes audio samples. */
class SpotifyApi(private val auth: SpotifyAuth, private val transport: HttpTransport) : PlayerControl {

    suspend fun currentUser(): SpotifyUser {
        val json = requireObject(call("GET", "/me"))
        val id = json.string("id").orEmpty()
        return SpotifyUser(id, json.string("display_name") ?: id)
    }

    suspend fun playlists(maxPages: Int = 10): List<Playlist> {
        val result = mutableListOf<Playlist>()
        for (page in 0 until maxPages) {
            val json = requireObject(call("GET", "/me/playlists?limit=50&offset=${page * 50}"))
            result += json.array("items").mapNotNull { it.obj()?.let(::parsePlaylist) }
            if (json.string("next") == null) break
        }
        return result
    }

    override suspend fun playbackState(): PlaybackState? {
        val response = call("GET", "/me/player")
        if (response.status == 204 || response.body.isBlank()) return null
        val json = requireObject(response)
        return PlaybackState(
            isPlaying = json.boolean("is_playing"),
            track = json.obj("item")?.let(::parseTrack),
            progressMs = json.long("progress_ms") ?: 0,
            device = json.obj("device")?.let(::parseDevice),
            contextUri = json.obj("context")?.string("uri"),
        )
    }

    override suspend fun devices(): List<Device> =
        requireObject(call("GET", "/me/player/devices")).array("devices").mapNotNull { it.obj()?.let(::parseDevice) }

    override suspend fun play(target: SpotifyUri, deviceId: String?) {
        val body = if (target.type == SpotifyUri.Type.TRACK) {
            JsonObject(mapOf("uris" to JsonArray(listOf(JsonPrimitive(target.value)))))
        } else {
            JsonObject(mapOf("context_uri" to JsonPrimitive(target.value)))
        }
        call("PUT", "/me/player/play" + deviceQuery(deviceId), body.toString())
    }

    override suspend fun resume(deviceId: String?) {
        call("PUT", "/me/player/play" + deviceQuery(deviceId))
    }

    override suspend fun pause() {
        call("PUT", "/me/player/pause")
    }

    suspend fun next() {
        call("POST", "/me/player/next")
    }

    suspend fun previous() {
        call("POST", "/me/player/previous")
    }

    suspend fun seek(positionMs: Long) {
        call("PUT", "/me/player/seek?position_ms=${positionMs.coerceAtLeast(0)}")
    }

    private fun deviceQuery(deviceId: String?) = deviceId?.let { "?" + formEncode(mapOf("device_id" to it)) }.orEmpty()

    private suspend fun call(method: String, path: String, body: String? = null): HttpResponse {
        var token = auth.accessToken()
        var response = send(method, path, body, token)
        if (response.status == 401) {
            token = auth.accessToken(rejected = token)
            response = send(method, path, body, token)
        }
        if (response.status in 200..299) return response

        val error = parseObject(response.body)?.obj("error")
        val message = error?.string("message") ?: "no details"
        val reason = error?.string("reason")
        throw when {
            response.status == 401 -> SpotifyError.ReauthRequired()
            reason == "PREMIUM_REQUIRED" -> SpotifyError.PremiumRequired()
            reason == "NO_ACTIVE_DEVICE" -> SpotifyError.NoActiveDevice()
            response.status == 403 -> SpotifyError.Forbidden(message)
            reason == "QUOTA_EXCEEDED" -> SpotifyError.QuotaExceeded(response.retryAfterSeconds ?: 3600)
            response.status == 429 -> SpotifyError.RateLimited(response.retryAfterSeconds ?: 1)
            else -> SpotifyError.Api(response.status, message)
        }
    }

    private suspend fun send(method: String, path: String, body: String?, token: String): HttpResponse {
        val headers = mutableMapOf("Authorization" to "Bearer $token")
        if (body != null) headers["Content-Type"] = "application/json"
        return transport.execute(HttpRequest(method, BASE_URL + path, headers, body))
    }

    private fun requireObject(response: HttpResponse): JsonObject =
        parseObject(response.body) ?: throw SpotifyError.Api(response.status, "unreadable reply")

    private fun parseTrack(json: JsonObject): Track? {
        val uri = json.string("uri") ?: return null
        val artists = json.array("artists").mapNotNull { it.obj()?.string("name") }.joinToString(", ")
        // Podcast episodes have no album or artists, only their own images and show.
        val images = json.obj("album")?.array("images") ?: json.array("images")
        return Track(
            uri = uri,
            name = json.string("name").orEmpty(),
            artists = artists.ifEmpty { json.obj("show")?.string("name").orEmpty() },
            artworkUrl = images.firstOrNull().obj()?.string("url"),
            externalUrl = json.obj("external_urls")?.string("spotify"),
            durationMs = json.long("duration_ms") ?: 0,
        )
    }

    private fun parseDevice(json: JsonObject): Device? {
        val id = json.string("id") ?: return null
        return Device(
            id,
            json.string("name").orEmpty(),
            json.string("type").orEmpty(),
            json.boolean("is_active"),
            json.boolean("is_restricted"),
        )
    }

    private fun parsePlaylist(json: JsonObject): Playlist? {
        val uri = json.string("uri") ?: return null
        // February 2026 renamed "tracks" to "items"; older quota modes still send "tracks".
        val count = (json.obj("items") ?: json.obj("tracks"))?.long("total")?.toInt()
        return Playlist(uri, json.string("name").orEmpty(), count, json.array("images").firstOrNull().obj()?.string("url"))
    }

    private companion object {
        const val BASE_URL = "https://api.spotify.com/v1"
    }
}
