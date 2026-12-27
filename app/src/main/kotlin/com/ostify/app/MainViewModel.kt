package com.ostify.app

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ostify.core.GameProfile
import com.ostify.core.PlaybackState
import com.ostify.core.Playlist
import com.ostify.core.SpotifyError
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class UiState(
    val connected: Boolean = false,
    val userName: String? = null,
    val clientId: String = "",
    val playback: PlaybackState? = null,
    val playlists: List<Playlist> = emptyList(),
    val profiles: List<GameProfile> = emptyList(),
    val activeIds: Set<String> = emptySet(),
    val autoResume: Boolean = true,
    val error: String? = null,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as OstifyApp
    private val mutable = MutableStateFlow(
        UiState(
            connected = app.auth.isConnected,
            clientId = app.tokens.clientId().orEmpty(),
            autoResume = app.settings.autoResume,
        ),
    )
    val state = mutable.asStateFlow()
    val sessionStatus = app.sessionStatus.asStateFlow()

    init {
        reloadProfiles()
        if (app.auth.isConnected) loadAccount()
    }

    private fun attempt(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: SpotifyError) {
                report(e)
            }
        }
    }

    private fun report(error: SpotifyError) {
        mutable.update { it.copy(error = error.message, connected = app.auth.isConnected) }
    }

    fun dismissError() = mutable.update { it.copy(error = null) }

    /** Returns the sign-in page to open, or null if there is no client ID yet. */
    fun signInUrl(clientId: String): Uri? {
        if (clientId.isBlank()) return null
        val url = app.auth.authorizationUrl(clientId)
        mutable.update { it.copy(clientId = clientId.trim(), error = null) }
        return Uri.parse(url)
    }

    fun onRedirect(uri: String) = attempt {
        app.auth.completeAuthorization(uri)
        mutable.update { it.copy(connected = true, error = null) }
        loadAccount()
    }

    fun disconnect() {
        SessionService.stop(app)
        app.auth.disconnect()
        app.profiles.clearSoundtracks()
        reloadProfiles()
        app.sessionStatus.value = null
        mutable.update { it.copy(connected = false, userName = null, playback = null, playlists = emptyList()) }
    }

    fun loadAccount() = attempt {
        val name = app.api.currentUser().displayName
        mutable.update { it.copy(userName = name) }
        val playlists = app.api.playlists()
        mutable.update { it.copy(playlists = playlists) }
    }

    /** Runs while the UI is visible. */
    suspend fun poll() {
        while (true) {
            var wait = 3000L
            if (app.auth.isConnected) {
                try {
                    val playback = app.api.playbackState()
                    mutable.update { it.copy(playback = playback, connected = true) }
                } catch (e: SpotifyError.RateLimited) {
                    wait = e.retryAfterSeconds * 1000 + 1000
                    report(e)
                } catch (e: SpotifyError.QuotaExceeded) {
                    wait = e.retryAfterSeconds * 1000
                    report(e)
                } catch (e: SpotifyError) {
                    report(e)
                    wait = 10_000
                }
            }
            delay(wait)
        }
    }

    private fun command(block: suspend () -> Unit) = attempt {
        block()
        delay(600) // Spotify applies commands asynchronously.
        val playback = app.api.playbackState()
        mutable.update { it.copy(playback = playback, error = null) }
    }

    fun togglePlay() = command {
        if (state.value.playback?.isPlaying == true) {
            app.coordinator.userPaused()
            app.api.pause()
        } else {
            app.coordinator.userResumed()
            app.api.resume(state.value.playback?.device?.id)
        }
    }

    fun next() = command { app.api.next() }
    fun previous() = command { app.api.previous() }
    fun seek(positionMs: Long) = command { app.api.seek(positionMs) }

    fun setAutoResume(value: Boolean) {
        app.settings.autoResume = value
        mutable.update { it.copy(autoResume = value) }
    }

    fun save(profile: GameProfile) {
        app.profiles.save(profile)
        reloadProfiles()
    }

    fun delete(id: String) {
        app.profiles.delete(id)
        reloadProfiles()
    }

    fun select(id: String) {
        app.profiles.select(id)
        reloadProfiles()
    }

    /** Selects the profile, starts its soundtrack and opens its app. */
    fun launch(profile: GameProfile) {
        val intent = app.packageManager.getLaunchIntentForPackage(profile.packageName)
        if (intent == null) {
            mutable.update { it.copy(error = "${profile.name}: that app is not installed.") }
            return
        }
        select(profile.id)
        app.coordinator.reset()
        attempt {
            // With detection running the service starts the music; otherwise do it here, before leaving.
            if (!SessionService.running.value && app.auth.isConnected) app.coordinator.tick(profile.packageName)
            try {
                app.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: ActivityNotFoundException) {
                mutable.update { it.copy(error = "Could not open ${profile.name}.") }
            }
        }
    }

    private fun reloadProfiles() {
        val all = app.profiles.all()
        val active = all.mapNotNull { app.profiles.activeFor(it.packageName)?.id }.toSet()
        mutable.update { it.copy(profiles = all, activeIds = active) }
    }
}
