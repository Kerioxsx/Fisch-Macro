package com.ostify.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** How the user silenced the game's own music. OSTify records this; it cannot do or verify it. */
enum class SuppressionMethod(val label: String) {
    NONE("Not set up: game music still plays"),
    IN_GAME_SETTING("In-game music volume set to 0"),
    EMULATOR_SETTING("Emulator or container audio setting"),
    MOD_OR_PATCH("Game-specific mod or patch"),
    NOT_POSSIBLE("Game cannot separate music from effects"),
}

data class GameProfile(
    val id: String,
    val name: String,
    val packageName: String,
    val soundtrackUri: String? = null,
    val soundtrackName: String? = null,
    val suppression: SuppressionMethod = SuppressionMethod.NONE,
    val notes: String = "",
)

interface ProfileStore {
    fun read(): String?
    fun write(data: String)
}

/**
 * GameNative and emulators run every game under one package name, so Android cannot tell
 * which game is open. The profile last selected for a package is the one that applies.
 */
class ProfileRepository(private val store: ProfileStore) {
    private var profiles = mutableListOf<GameProfile>()
    private val selected = mutableMapOf<String, String>()

    init {
        load()
    }

    @Synchronized
    fun all(): List<GameProfile> = profiles.toList()

    @Synchronized
    fun save(profile: GameProfile) {
        val index = profiles.indexOfFirst { it.id == profile.id }
        if (index >= 0) profiles[index] = profile else profiles.add(profile)
        selected.getOrPut(profile.packageName) { profile.id }
        persist()
    }

    @Synchronized
    fun delete(id: String) {
        profiles.removeAll { it.id == id }
        selected.values.removeAll { it == id }
        persist()
    }

    /** Removes everything that came from the Spotify account; the games themselves stay. */
    @Synchronized
    fun clearSoundtracks() {
        profiles.replaceAll { it.copy(soundtrackUri = null, soundtrackName = null) }
        persist()
    }

    @Synchronized
    fun select(id: String) {
        val profile = profiles.firstOrNull { it.id == id } ?: return
        selected[profile.packageName] = id
        persist()
    }

    @Synchronized
    fun activeFor(packageName: String): GameProfile? =
        profiles.firstOrNull { it.id == selected[packageName] && it.packageName == packageName }
            ?: profiles.firstOrNull { it.packageName == packageName }

    private fun persist() {
        val list = profiles.map { p ->
            JsonObject(
                buildMap {
                    put("id", JsonPrimitive(p.id))
                    put("name", JsonPrimitive(p.name))
                    put("package", JsonPrimitive(p.packageName))
                    p.soundtrackUri?.let { put("uri", JsonPrimitive(it)) }
                    p.soundtrackName?.let { put("soundtrack", JsonPrimitive(it)) }
                    put("suppression", JsonPrimitive(p.suppression.name))
                    put("notes", JsonPrimitive(p.notes))
                },
            )
        }
        val root = JsonObject(
            mapOf(
                "profiles" to JsonArray(list),
                "selected" to JsonObject(selected.mapValues { JsonPrimitive(it.value) }),
            ),
        )
        store.write(Json.encodeToString(JsonObject.serializer(), root))
    }

    private fun load() {
        val root = store.read()?.let(::parseObject) ?: return
        profiles = root.array("profiles").mapNotNull { element ->
            val p = element.obj() ?: return@mapNotNull null
            GameProfile(
                id = p.string("id") ?: return@mapNotNull null,
                name = p.string("name").orEmpty(),
                packageName = p.string("package") ?: return@mapNotNull null,
                soundtrackUri = p.string("uri"),
                soundtrackName = p.string("soundtrack"),
                suppression = SuppressionMethod.entries.firstOrNull { it.name == p.string("suppression") }
                    ?: SuppressionMethod.NONE,
                notes = p.string("notes").orEmpty(),
            )
        }.toMutableList()
        root.obj("selected")?.keys?.forEach { key ->
            root.obj("selected")?.string(key)?.let { selected[key] = it }
        }
    }
}
