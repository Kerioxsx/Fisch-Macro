package com.ostify.core

data class Track(
    val uri: String,
    val name: String,
    val artists: String,
    val artworkUrl: String?,
    val externalUrl: String?,
    val durationMs: Long,
)

data class Device(val id: String, val name: String, val type: String, val isActive: Boolean, val isRestricted: Boolean)

data class PlaybackState(
    val isPlaying: Boolean,
    val track: Track?,
    val progressMs: Long,
    val device: Device?,
    val contextUri: String?,
)

data class Playlist(val uri: String, val name: String, val trackCount: Int?, val artworkUrl: String?)

data class SpotifyUser(val id: String, val displayName: String)

/** Every failure the UI has to explain. */
sealed class SpotifyError(message: String) : Exception(message) {
    class NotConnected : SpotifyError("Connect your Spotify account first.")
    class ReauthRequired : SpotifyError("Your Spotify session has expired. Connect again.")
    class AuthFailed(detail: String) : SpotifyError("Spotify sign-in failed: $detail")
    class PremiumRequired : SpotifyError("Spotify Premium is required to control playback.")
    class NoActiveDevice : SpotifyError("No Spotify device is available. Open Spotify, play anything once, then retry.")
    class Forbidden(detail: String) : SpotifyError(
        "Spotify refused the request: $detail. In Development Mode, your account must be on the app's user list.",
    )
    class RateLimited(val retryAfterSeconds: Long) : SpotifyError("Spotify rate limit. Retry in $retryAfterSeconds s.")
    class QuotaExceeded(val retryAfterSeconds: Long) :
        SpotifyError("Your Spotify app has used up its request quota. Try again later.")
    class Network(detail: String) : SpotifyError("Cannot reach Spotify ($detail). Check your connection.")
    class Api(val status: Int, detail: String) : SpotifyError("Spotify error $status: $detail")
}
