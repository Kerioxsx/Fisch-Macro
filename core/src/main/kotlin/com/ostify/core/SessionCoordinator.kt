package com.ostify.core

sealed interface SessionEvent {
    data class Started(val profile: GameProfile) : SessionEvent
    data class Ended(val profile: GameProfile) : SessionEvent
    data class Resumed(val profile: GameProfile) : SessionEvent
    data class Interrupted(val profile: GameProfile) : SessionEvent
    data class Failed(val message: String) : SessionEvent
}

/**
 * Starts a profile's soundtrack when its app comes to the front, and resumes it once if
 * Spotify pauses during the launch window (typically the game taking audio focus).
 * A later pause is treated as the user's choice and left alone.
 */
class SessionCoordinator(
    private val player: PlayerControl,
    private val profiles: ProfileRepository,
    private val now: () -> Long = System::currentTimeMillis,
    private val autoResume: () -> Boolean = { true },
    private val onEvent: (SessionEvent) -> Unit = {},
) {
    private var active: GameProfile? = null
    private var startedAt = 0L
    private var resumeAvailable = false
    private var interruptionReported = false
    private var pausedByUser = false

    /** The user paused on purpose, so do not auto-resume this session. */
    fun userPaused() {
        resumeAvailable = false
        pausedByUser = true
    }

    fun userResumed() {
        pausedByUser = false
    }

    /** Forget the current session so the next tick starts it again. */
    fun reset() {
        active = null
        resumeAvailable = false
        pausedByUser = false
    }

    /** Call with the foreground package, or null when it is unknown. */
    suspend fun tick(foregroundPackage: String?) {
        if (foregroundPackage == null) return
        val profile = profiles.activeFor(foregroundPackage)
        val current = active
        if (current != null && profile?.id != current.id) {
            active = null
            onEvent(SessionEvent.Ended(current))
        }
        if (profile == null) return
        try {
            if (active == null) start(profile) else watch(profile)
        } catch (e: SpotifyError) {
            onEvent(SessionEvent.Failed(e.message.orEmpty()))
        }
    }

    private suspend fun start(profile: GameProfile) {
        // Marked active first so a failure is reported once, not on every tick.
        active = profile
        startedAt = now()
        resumeAvailable = false
        interruptionReported = false
        val target = profile.soundtrackUri?.let(SpotifyUri::parse)
        if (target != null) {
            val state = player.playbackState()
            // Coming back to a game continues the soundtrack instead of restarting it.
            val loaded = state != null &&
                (state.contextUri == target.value || state.track?.uri == target.value)
            if (!loaded) {
                pausedByUser = false
                player.play(target, pickDevice(state))
            } else if (!state!!.isPlaying && !pausedByUser) {
                player.resume(pickDevice(state))
            }
            resumeAvailable = !pausedByUser
        }
        onEvent(SessionEvent.Started(profile))
    }

    private suspend fun watch(profile: GameProfile) {
        if (!resumeAvailable || now() - startedAt > RESUME_WINDOW_MS) return
        val state = player.playbackState() ?: return
        if (state.isPlaying) return
        if (autoResume()) {
            resumeAvailable = false
            player.resume(state.device?.id)
            onEvent(SessionEvent.Resumed(profile))
        } else if (!interruptionReported) {
            interruptionReported = true
            onEvent(SessionEvent.Interrupted(profile))
        }
    }

    /** With no active device, fall back to this phone or the only device there is. */
    private suspend fun pickDevice(state: PlaybackState?): String? {
        state?.device?.let { if (it.isActive) return it.id }
        val usable = player.devices().filterNot { it.isRestricted }
        val device = usable.firstOrNull { it.isActive }
            ?: usable.firstOrNull { it.type.equals("Smartphone", ignoreCase = true) }
            ?: usable.singleOrNull()
            ?: throw SpotifyError.NoActiveDevice()
        return device.id
    }

    companion object {
        const val RESUME_WINDOW_MS = 20_000L
    }
}
