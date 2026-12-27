package com.ostify.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.ostify.core.PendingAuth
import com.ostify.core.ProfileStore
import com.ostify.core.TokenStore
import com.ostify.core.Tokens
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Tokens and the PKCE verifier, encrypted with an AES key that never leaves the Android Keystore. */
class SecureTokenStore(context: Context) : TokenStore {
    private val prefs = context.getSharedPreferences("spotify_session", Context.MODE_PRIVATE)

    override fun tokens(): Tokens? {
        val parts = read("tokens")?.split('\n') ?: return null
        if (parts.size != 3) return null
        return Tokens(parts[0], parts[1], parts[2].toLongOrNull() ?: return null)
    }

    override fun saveTokens(tokens: Tokens?) =
        write("tokens", tokens?.let { "${it.accessToken}\n${it.refreshToken}\n${it.expiresAtMillis}" })

    override fun pending(): PendingAuth? {
        val parts = read("pending")?.split('\n') ?: return null
        if (parts.size != 3) return null
        return PendingAuth(parts[0], parts[1], parts[2])
    }

    override fun savePending(pending: PendingAuth?) =
        write("pending", pending?.let { "${it.verifier}\n${it.state}\n${it.clientId}" })

    // The client ID is public, not a secret.
    override fun clientId(): String? = prefs.getString("client_id", null)

    override fun saveClientId(clientId: String) {
        prefs.edit().putString("client_id", clientId).apply()
    }

    private fun write(name: String, value: String?) {
        if (value == null) {
            prefs.edit().remove(name).apply()
            return
        }
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val sealed = cipher.iv + cipher.doFinal(value.toByteArray())
        prefs.edit().putString(name, Base64.encodeToString(sealed, Base64.NO_WRAP)).apply()
    }

    private fun read(name: String): String? {
        val stored = prefs.getString(name, null) ?: return null
        return try {
            val sealed = Base64.decode(stored, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION).apply {
                init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, sealed, 0, IV_BYTES))
            }
            String(cipher.doFinal(sealed, IV_BYTES, sealed.size - IV_BYTES))
        } catch (e: GeneralSecurityException) {
            null // Key lost or data damaged: the user signs in again.
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build(),
            )
            generateKey()
        }
    }

    private companion object {
        const val ALIAS = "ostify_tokens"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
    }
}

class PrefsProfileStore(context: Context) : ProfileStore {
    private val prefs = context.getSharedPreferences("profiles", Context.MODE_PRIVATE)
    override fun read(): String? = prefs.getString("data", null)
    override fun write(data: String) {
        prefs.edit().putString("data", data).apply()
    }
}

class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    var autoResume: Boolean
        get() = prefs.getBoolean("auto_resume", true)
        set(value) = prefs.edit().putBoolean("auto_resume", value).apply()
}
