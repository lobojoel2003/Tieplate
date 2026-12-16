package tieplate.app.data

import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.core.content.edit
import tieplate.core.ledger.SigningKey
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Holds this device's Ed25519 signing key. */
interface KeyVault {
    fun signingKey(): SigningKey

    fun reset()
}

/**
 * The Ed25519 private key is kept encrypted with an AES-256-GCM key that never
 * leaves the Android Keystore (hardware-backed where the device supports it).
 * The key never leaves the device: a new device registers a new key.
 */
class AndroidKeyVault(
    private val prefs: SharedPreferences,
) : KeyVault {
    @Volatile private var cached: SigningKey? = null

    override fun signingKey(): SigningKey =
        cached ?: synchronized(this) {
            cached ?: (load() ?: create()).also { cached = it }
        }

    override fun reset() {
        synchronized(this) {
            prefs.edit { remove(PREF) }
            cached = null
        }
    }

    private fun load(): SigningKey? {
        val stored = prefs.getString(PREF, null) ?: return null
        val bytes = Base64.getDecoder().decode(stored)
        val iv = bytes.copyOfRange(0, 12)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, wrappingKey(), GCMParameterSpec(128, iv))
        return SigningKey(cipher.doFinal(bytes.copyOfRange(12, bytes.size)))
    }

    private fun create(): SigningKey {
        val key = SigningKey.generate()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, wrappingKey())
        val sealed = cipher.iv + cipher.doFinal(key.privateKey)
        prefs.edit { putString(PREF, Base64.getEncoder().encodeToString(sealed)) }
        return key
    }

    private fun wrappingKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec
                .Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    private companion object {
        const val ALIAS = "tieplate.signing.wrap"
        const val PREF = "signing_key_sealed"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}

/** For tests and previews. */
class InMemoryKeyVault(
    private var key: SigningKey = SigningKey.generate(),
) : KeyVault {
    override fun signingKey(): SigningKey = key

    override fun reset() {
        key = SigningKey.generate()
    }
}
