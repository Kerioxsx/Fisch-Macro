package com.ostify.app

import android.app.Application
import com.ostify.core.ProfileRepository
import com.ostify.core.SessionCoordinator
import com.ostify.core.SessionEvent
import com.ostify.core.SpotifyApi
import com.ostify.core.SpotifyAuth
import com.ostify.core.UrlConnectionTransport
import kotlinx.coroutines.flow.MutableStateFlow

class OstifyApp : Application() {
    lateinit var tokens: SecureTokenStore
        private set
    lateinit var settings: Settings
        private set
    lateinit var auth: SpotifyAuth
        private set
    lateinit var api: SpotifyApi
        private set
    lateinit var profiles: ProfileRepository
        private set
    lateinit var coordinator: SessionCoordinator
        private set

    /** Latest thing the background session did, shown in the UI and the notification. */
    val sessionStatus = MutableStateFlow<String?>(null)

    override fun onCreate() {
        super.onCreate()
        val transport = UrlConnectionTransport()
        tokens = SecureTokenStore(this)
        settings = Settings(this)
        auth = SpotifyAuth(transport, tokens)
        api = SpotifyApi(auth, transport)
        profiles = ProfileRepository(PrefsProfileStore(this))
        coordinator = SessionCoordinator(
            api,
            profiles,
            autoResume = { settings.autoResume },
            onEvent = { sessionStatus.value = describe(it) },
        )
    }

    private fun describe(event: SessionEvent) = when (event) {
        is SessionEvent.Started -> "Profile active: ${event.profile.name}"
        is SessionEvent.Ended -> "Left ${event.profile.name}"
        is SessionEvent.Resumed -> "Resumed Spotify after ${event.profile.name} interrupted it"
        is SessionEvent.Interrupted -> "Spotify was paused while ${event.profile.name} started. Resume it manually."
        is SessionEvent.Failed -> event.message
    }
}
