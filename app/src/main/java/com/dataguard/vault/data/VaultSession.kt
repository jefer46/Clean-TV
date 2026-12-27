package com.dataguard.vault.data

import android.content.Context
import android.security.keystore.KeyPermanentlyInvalidatedException
import com.dataguard.vault.security.DeviceKey
import org.json.JSONArray
import java.io.File
import java.security.GeneralSecurityException
import java.security.UnrecoverableKeyException
import javax.crypto.AEADBadTagException
import javax.crypto.KeyGenerator

/** The device key is gone, so this vault can never be opened again on this phone. */
class KeyLostException(cause: Throwable? = null) : Exception("device key lost", cause)

/** Data from version 0.1.0 could not be read. It is left untouched. */
class MigrationException(cause: Throwable) : Exception("old vault unreadable", cause)

/** Opens, creates, migrates and resets the vault. Call right after the user authenticated. */
class VaultSession(context: Context) {
    private val root = context.applicationContext.filesDir
    private val dir = File(root, "vault")
    private val keyFile = File(dir, "key")

    private val legacyIndex = File(root, "vault.index.enc")
    private val legacyBlobs = File(root, "vault_blobs")

    data class Opened(val store: VaultStore, val unreadableOldFiles: Int = 0)

    @Synchronized
    fun open(): Opened {
        if (!keyFile.exists()) return create()
        val key = try {
            DeviceKey.unwrap(keyFile.readBytes())
        } catch (e: KeyPermanentlyInvalidatedException) {
            throw KeyLostException(e)
        } catch (e: AEADBadTagException) {
            throw KeyLostException(e)
        } catch (e: UnrecoverableKeyException) {
            // Android 10 reports the invalidated key this way, keeping only the message of the real
            // exception. Anything else may be temporary, so it must not lead to the reset screen.
            val invalidated = e.cause is KeyPermanentlyInvalidatedException ||
                e.message.orEmpty().contains("auth credentials")
            throw if (invalidated) KeyLostException(e) else e
        } ?: throw KeyLostException()
        return Opened(VaultStore(dir, key))
    }

    /** Builds a complete vault beside the final location; the rename at the end makes it real. */
    private fun create(): Opened {
        val staging = File(root, "vault.new").apply { deleteRecursively(); mkdirs() }
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        File(staging, "key").writeBytes(DeviceKey.wrapWithNewKey(key))
        val store = VaultStore(staging, key)
        val migrating = legacyIndex.exists()
        var unreadable = 0
        val items = if (migrating) {
            readLegacyIndex().mapNotNull { item ->
                if (item.type != VaultType.FILE) return@mapNotNull item
                try {
                    val plain = DeviceKey.legacyDecrypt(File(legacyBlobs, item.body).readBytes())
                    item.copy(body = store.writeBlob(plain.inputStream()).first)
                } catch (e: Exception) {
                    unreadable++
                    null
                }
            }
        } else emptyList()
        store.initialise(items)
        store.load()
        dir.deleteRecursively()
        if (!staging.renameTo(dir)) throw java.io.IOException("could not create the vault")

        // The old copy goes only when every record made it across.
        if (unreadable == 0) {
            legacyIndex.delete()
            legacyBlobs.deleteRecursively()
            if (DeviceKey.hasLegacyKey()) DeviceKey.deleteLegacyKey()
        }
        return Opened(VaultStore(dir, key), unreadable)
    }

    private fun readLegacyIndex(): List<VaultItem> = try {
        val array = JSONArray(String(DeviceKey.legacyDecrypt(legacyIndex.readBytes())))
        List(array.length()) { VaultItem.fromJson(array.getJSONObject(it)) }
    } catch (e: GeneralSecurityException) {
        throw MigrationException(e)
    } catch (e: org.json.JSONException) {
        throw MigrationException(e)
    } catch (e: IllegalStateException) {
        throw MigrationException(e)
    }

    /** Deletes a vault that can no longer be opened so a new one can be made. */
    @Synchronized
    fun reset() {
        dir.deleteRecursively()
        legacyIndex.delete()
        legacyBlobs.deleteRecursively()
        if (DeviceKey.hasLegacyKey()) DeviceKey.deleteLegacyKey()
    }
}
