package com.ostify.core

/** A playable Spotify reference, parsed from a `spotify:` URI or an open.spotify.com link. */
data class SpotifyUri(val type: Type, val id: String) {
    enum class Type { TRACK, PLAYLIST, ALBUM }

    val value: String get() = "spotify:${type.name.lowercase()}:$id"

    companion object {
        private val URI = Regex("^spotify:(track|playlist|album):([A-Za-z0-9]+)$")
        private val LINK = Regex(
            "^https://open\\.spotify\\.com/(?:intl-[A-Za-z-]+/)?(track|playlist|album)/([A-Za-z0-9]+)/?(?:\\?.*)?$",
        )

        fun parse(input: String): SpotifyUri? {
            val text = input.trim()
            val match = URI.matchEntire(text) ?: LINK.matchEntire(text) ?: return null
            val (type, id) = match.destructured
            return SpotifyUri(Type.valueOf(type.uppercase()), id)
        }
    }
}
