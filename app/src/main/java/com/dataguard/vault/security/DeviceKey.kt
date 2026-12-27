package com.dataguard.vault.security

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The Android Keystore key that wraps the vault's data key.
 *
 * The Keystore itself refuses to use this key unless the owner passed a fingerprint or screen-lock
 * check in the last [AUTH_WINDOW_SECONDS] seconds, so skipping the app's lock screen gains nothing.
 * Turning off the phone's screen lock destroys the key for good; only a backup helps after that.
 */
object DeviceKey {
    private const val STORE = "AndroidKeyStore"
    private const val ALIAS = "dataguard_wrap_v2"
    private const val AUTH_WINDOW_SECONDS = 15

    /** Key used by 0.1.0, which had no authentication requirement. Only read during migration. */
    private const val LEGACY_ALIAS = "dataguard_master_key"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV = 12

    private val store: KeyStore get() = KeyStore.getInstance(STORE).apply { load(null) }

    private fun existing(alias: String): SecretKey? = store.getKey(alias, null) as? SecretKey

    private fun create(): SecretKey {
        val spec = KeyGenParameterSpec.Builder(
            ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    setUserAuthenticationParameters(
                        AUTH_WINDOW_SECONDS,
                        KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL,
                    )
                } else {
                    @Suppress("DEPRECATION")
                    setUserAuthenticationValidityDurationSeconds(AUTH_WINDOW_SECONDS)
                }
            }
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE)
            .apply { init(spec) }.generateKey()
    }

    /** Wraps under a brand new device key. Only call when no vault depends on the old one. */
    fun wrapWithNewKey(dataKey: SecretKey): ByteArray {
        // Android 10 refuses to delete an invalidated key, but creating one replaces it anyway.
        runCatching { store.deleteEntry(ALIAS) }
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, create()) }
        return cipher.iv + cipher.doFinal(dataKey.encoded)
    }

    /** Null when the device key no longer exists. */
    fun unwrap(wrapped: ByteArray): SecretKey? {
        val key = existing(ALIAS) ?: return null
        return SecretKeySpec(open(key, wrapped), "AES")
    }

    fun hasLegacyKey(): Boolean = store.containsAlias(LEGACY_ALIAS)

    fun legacyDecrypt(blob: ByteArray): ByteArray =
        open(existing(LEGACY_ALIAS) ?: error("no legacy key"), blob)

    fun deleteLegacyKey() = store.deleteEntry(LEGACY_ALIAS)

    private fun open(key: SecretKey, blob: ByteArray): ByteArray =
        Cipher.getInstance(TRANSFORMATION).run {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, blob, 0, IV))
            doFinal(blob, IV, blob.size - IV)
        }
}
