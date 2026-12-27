package com.dataguard.vault.data

import android.content.Context
import com.dataguard.vault.security.CryptoManager
import org.json.JSONArray
import java.io.File

/**
 * The single encrypted index of every vault item.
 *
 * All items are serialized to one JSON array, encrypted as a whole with
 * [CryptoManager], and written to internal storage (app-private, not world
 * readable). Reads decrypt the whole index into memory for the unlocked session.
 *
 * File blobs (photos/documents) are stored separately under files/vault_blobs/,
 * each encrypted on its own; the index only keeps a FILE record pointing at them.
 */
class VaultStore(context: Context) {

    private val appContext = context.applicationContext
    private val indexFile = File(appContext.filesDir, "vault.index.enc")
    val blobDir = File(appContext.filesDir, "vault_blobs").apply { mkdirs() }

    @Synchronized
    fun load(): MutableList<VaultItem> {
        if (!indexFile.exists()) return mutableListOf()
        return try {
            val json = CryptoManager.decryptString(indexFile.readBytes())
            val arr = JSONArray(json)
            MutableList(arr.length()) { VaultItem.fromJson(arr.getJSONObject(it)) }
        } catch (e: Exception) {
            // A decrypt failure means a tampered or key-wiped index. Fail closed:
            // return empty rather than crashing or exposing partial data.
            mutableListOf()
        }
    }

    @Synchronized
    fun save(items: List<VaultItem>) {
        val arr = JSONArray()
        items.forEach { arr.put(it.toJson()) }
        val encrypted = CryptoManager.encryptString(arr.toString())
        // Write to a temp file then atomically rename, so a crash mid-write
        // cannot leave a half-written (unreadable) index.
        val tmp = File(indexFile.parentFile, indexFile.name + ".tmp")
        tmp.writeBytes(encrypted)
        if (!tmp.renameTo(indexFile)) {
            indexFile.writeBytes(encrypted)
            tmp.delete()
        }
    }

    fun upsert(item: VaultItem) {
        val items = load()
        val idx = items.indexOfFirst { it.id == item.id }
        if (idx >= 0) items[idx] = item.copy(updatedAt = System.currentTimeMillis())
        else items.add(item)
        save(items)
    }

    fun delete(id: String) {
        val items = load()
        items.find { it.id == id }?.let { gone ->
            if (gone.type == VaultType.FILE && gone.body.isNotEmpty()) {
                File(blobDir, gone.body).delete()
            }
        }
        save(items.filterNot { it.id == id })
    }

    /** Encrypts [plaintext] bytes of a file and stores it; returns the blob name. */
    fun writeBlob(name: String, plaintext: ByteArray): String {
        val blobName = "${System.currentTimeMillis()}_$name.enc"
        File(blobDir, blobName).writeBytes(CryptoManager.encrypt(plaintext))
        return blobName
    }

    fun readBlob(blobName: String): ByteArray =
        CryptoManager.decrypt(File(blobDir, blobName).readBytes())

    /** Nuclear option: wipe the key and every stored byte. Unrecoverable. */
    fun wipeEverything() {
        indexFile.delete()
        blobDir.listFiles()?.forEach { it.delete() }
        CryptoManager.wipeMasterKey()
    }
}
