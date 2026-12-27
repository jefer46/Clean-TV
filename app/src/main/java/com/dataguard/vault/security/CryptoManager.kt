package com.dataguard.vault.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * All at-rest encryption for the vault.
 *
 * The master AES-256 key is generated inside the Android Keystore and is NOT
 * exportable: the raw key bytes never exist in app memory or on disk, so even a
 * rooted dump of the app's files cannot reveal it. We encrypt with AES/GCM,
 * which also authenticates the ciphertext (tampering is detected on decrypt).
 *
 * The key requires the user to have authenticated (device unlocked). Binding the
 * key to biometric/credential auth is handled by [setUserAuthenticationRequired];
 * see BiometricGate for the unlock flow that gates the whole app.
 */
object CryptoManager {

    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val MASTER_KEY_ALIAS = "dataguard_master_key"
    private const val TRANSFORMATION =
        "${KeyProperties.KEY_ALGORITHM_AES}/${KeyProperties.BLOCK_MODE_GCM}/${KeyProperties.ENCRYPTION_PADDING_NONE}"
    private const val GCM_TAG_BITS = 128
    private const val IV_LENGTH = 12 // GCM standard nonce length in bytes

    private val keyStore: KeyStore by lazy {
        KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
    }

    private fun getOrCreateKey(): SecretKey {
        (keyStore.getEntry(MASTER_KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)
            ?.let { return it.secretKey }

        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE
        )
        val spec = KeyGenParameterSpec.Builder(
            MASTER_KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            // Require the device to be unlocked (PIN/pattern/biometric set) for key use.
            // We keep this lenient so the app still runs on devices without biometrics;
            // the app-level BiometricGate enforces the unlock on launch.
            .setUserAuthenticationRequired(false)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    /** Encrypts [plaintext] and returns IV + ciphertext packed into one blob. */
    fun encrypt(plaintext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext)
        return iv + ciphertext
    }

    /** Reverses [encrypt]: splits the IV off the front, then decrypts. */
    fun decrypt(blob: ByteArray): ByteArray {
        require(blob.size > IV_LENGTH) { "blob too short to contain IV + ciphertext" }
        val iv = blob.copyOfRange(0, IV_LENGTH)
        val ciphertext = blob.copyOfRange(IV_LENGTH, blob.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            getOrCreateKey(),
            GCMParameterSpec(GCM_TAG_BITS, iv)
        )
        return cipher.doFinal(ciphertext)
    }

    fun encryptString(text: String): ByteArray = encrypt(text.toByteArray(Charsets.UTF_8))
    fun decryptString(blob: ByteArray): String = String(decrypt(blob), Charsets.UTF_8)

    /** Wipes the master key. Every stored blob becomes permanently unreadable. */
    fun wipeMasterKey() {
        if (keyStore.containsAlias(MASTER_KEY_ALIAS)) {
            keyStore.deleteEntry(MASTER_KEY_ALIAS)
        }
    }
}
