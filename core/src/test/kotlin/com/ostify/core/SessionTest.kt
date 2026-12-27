package com.ostify.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

private class FakePlayer : PlayerControl {
    var state: PlaybackState? = null
    var deviceList = listOf(Device("phone", "Thor", "Smartphone", false, false))
    val calls = mutableListOf<String>()
    override suspend fun playbackState() = state
    override suspend fun devices() = deviceList
    override suspend fun play(target: SpotifyUri, deviceId: String?) { calls += "play ${target.value} $deviceId" }
    override suspend fun resume(deviceId: String?) { calls += "resume" }
    override suspend fun pause() { calls += "pause" }
}

class SessionTest {
    private val player = FakePlayer()
    private val store = MemoryProfileStore()
    private val profiles = ProfileRepository(store).apply {
        save(GameProfile("1", "Hades", "app.gamenative", "spotify:playlist:a"))
        save(GameProfile("2", "Celeste", "app.gamenative", "spotify:playlist:b"))
    }
    private val events = mutableListOf<SessionEvent>()
    private var time = 0L
    private val coordinator = SessionCoordinator(player, profiles, now = { time }, onEvent = { events += it })

    private fun paused() = PlaybackState(false, null, 0, null, null)

    @Test
    fun `starts the selected profile once on the phone`() = runTest {
        profiles.select("2")
        coordinator.tick("app.gamenative")
        coordinator.tick(null)
        assertEquals(listOf("play spotify:playlist:b phone"), player.calls)
    }

    @Test
    fun `resumes only once, and only during launch`() = runTest {
        coordinator.tick("app.gamenative")
        player.state = paused()
        coordinator.tick("app.gamenative")
        coordinator.tick("app.gamenative")
        assertEquals(1, player.calls.count { it == "resume" })

        coordinator.tick("launcher")
        coordinator.tick("app.gamenative")
        player.calls.clear()
        time += SessionCoordinator.RESUME_WINDOW_MS + 1
        coordinator.tick("app.gamenative")
        assertTrue(player.calls.isEmpty())
    }

    @Test
    fun `missing device is reported once`() = runTest {
        player.deviceList = emptyList()
        coordinator.tick("app.gamenative")
        coordinator.tick("app.gamenative")
        assertEquals(1, events.filterIsInstance<SessionEvent.Failed>().size)
    }

    @Test
    fun `profiles and selection survive a restart`() {
        profiles.select("2")
        val restored = ProfileRepository(store)
        assertEquals("Celeste", restored.activeFor("app.gamenative")!!.name)
        restored.delete("2")
        assertEquals("Hades", restored.activeFor("app.gamenative")!!.name)
        assertNull(restored.activeFor("other"))
    }

    @Test
    fun `disconnecting forgets soundtracks but keeps games`() {
        profiles.clearSoundtracks()
        val restored = ProfileRepository(store)
        assertEquals(2, restored.all().size)
        assertTrue(restored.all().all { it.soundtrackUri == null })
    }

    @Test
    fun `a deliberate pause is not undone`() = runTest {
        coordinator.tick("app.gamenative")
        coordinator.userPaused()
        player.state = paused()
        coordinator.tick("app.gamenative")
        assertTrue("resume" !in player.calls)
    }

    @Test
    fun `leaving and returning keeps a deliberate pause`() = runTest {
        coordinator.tick("app.gamenative")
        coordinator.userPaused()
        player.state = PlaybackState(false, null, 0, null, "spotify:playlist:a")
        player.calls.clear()
        coordinator.tick("com.ostify.app")
        coordinator.tick("app.gamenative")
        assertTrue(player.calls.isEmpty())
    }

    @Test
    fun `returning to a game resumes rather than restarts`() = runTest {
        player.state = PlaybackState(false, null, 0, null, "spotify:playlist:a")
        coordinator.tick("app.gamenative")
        assertEquals(listOf("resume"), player.calls)
    }
}
