package com.dataguard.vault.data

import com.dataguard.vault.security.ChunkedCrypto
import com.dataguard.vault.security.CorruptDataException
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.util.UUID
import javax.crypto.SecretKey

/**
 * An unlocked vault: an encrypted index plus one encrypted blob per file.
 *
 * Reading never falls back to "empty". If the index cannot be read, [load] throws and nothing can be
 * saved over it, because every change starts from a successful [load].
 */
class VaultStore(private val dir: File, private val key: SecretKey) {
    private val index = File(dir, "index")
    private val previous = File(dir, "index.bak")
    private val blobs = File(dir, "blobs").apply { mkdirs() }

    /** Writes the first, empty index. */
    @Synchronized
    fun initialise(items: List<VaultItem> = emptyList()) {
        check(!index.exists() && !previous.exists()) { "vault already exists" }
        save(items)
    }

    @Synchronized
    fun load(): List<VaultItem> {
        var failure: Exception? = null
        for (file in listOf(index, previous)) {
            if (!file.exists()) continue
            try {
                return VaultItem.listFromBytes(ChunkedCrypto.decrypt(file.readBytes(), key, INDEX_AAD))
            } catch (e: Exception) {
                if (failure == null) failure = e
            }
        }
        throw CorruptDataException("vault index is missing or damaged", failure)
    }

    /** Applies [change] to the current items and saves the result. */
    @Synchronized
    fun update(change: (List<VaultItem>) -> List<VaultItem>): List<VaultItem> {
        val before = load()
        val after = change(before)
        if (after != before) save(after)
        val kept = after.filter { it.type == VaultType.FILE }.map { it.body }.toSet()
        // Only after the new index is safely on disk are dropped files removed.
        before.filter { it.type == VaultType.FILE && it.body !in kept }.forEach { blob(it.body).delete() }
        return after
    }

    private fun save(items: List<VaultItem>) {
        val tmp = File(dir, "index.tmp")
        val encrypted = ChunkedCrypto.encrypt(VaultItem.listToBytes(items), key, INDEX_AAD)
        FileOutputStream(tmp).use { it.write(encrypted); it.fd.sync() }
        // Never let a damaged index replace the good previous copy.
        if (index.exists() && readable(index)) replace(index, previous)
        replace(tmp, index)
    }

    private fun readable(file: File) = try {
        ChunkedCrypto.decrypt(file.readBytes(), key, INDEX_AAD); true
    } catch (e: IOException) {
        false
    }

    private fun replace(from: File, to: File) {
        if (!from.renameTo(to)) throw IOException("could not write ${to.name}")
    }

    private fun blob(name: String): File {
        require(name.isNotEmpty() && name.all { it.isLetterOrDigit() || it == '-' }) { "bad blob name" }
        return File(blobs, name)
    }

    /** Encrypts [input] straight to disk. Returns the blob name and its size. */
    fun writeBlob(input: InputStream, maxBytes: Long = Long.MAX_VALUE): Pair<String, Long> {
        val name = UUID.randomUUID().toString()
        val file = blob(name)
        try {
            var total = 0L
            ChunkedCrypto.encrypting(FileOutputStream(file).buffered(), key, name.toByteArray()).use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > maxBytes) throw TooLargeException()
                    out.write(buf, 0, n)
                }
            }
            // The caller may offer to delete the original next, so make sure this copy is really on disk.
            RandomAccessFile(file, "rw").use { it.fd.sync() }
            return name to total
        } catch (e: Exception) {
            file.delete()
            throw e
        }
    }

    fun openBlob(name: String): InputStream {
        val file = blob(name)
        if (!file.exists()) throw CorruptDataException("file is missing from the vault")
        return ChunkedCrypto.decrypting(file.inputStream().buffered(), key, name.toByteArray())
    }

    fun deleteBlob(name: String) { blob(name).delete() }

    /** Keeps half-written text, encrypted, when the app locks while the editor is open. */
    @Synchronized
    fun saveDraft(item: VaultItem) = File(dir, "draft").writeBytes(
        ChunkedCrypto.encrypt(item.toJson().toString().toByteArray(), key, DRAFT_AAD)
    )

    @Synchronized
    fun takeDraft(): VaultItem? {
        val file = File(dir, "draft")
        if (!file.exists()) return null
        return try {
            VaultItem.fromJson(JSONObject(String(ChunkedCrypto.decrypt(file.readBytes(), key, DRAFT_AAD))))
        } catch (e: Exception) {
            null
        } finally {
            file.delete()
        }
    }

    class TooLargeException : IOException("file too large")

    companion object {
        private val INDEX_AAD = "index".toByteArray()
        private val DRAFT_AAD = "draft".toByteArray()
        const val TRASH_DAYS = 30
        private const val DAY = 24L * 60 * 60 * 1000

        fun withoutExpiredTrash(items: List<VaultItem>, now: Long = System.currentTimeMillis()) =
            items.filterNot { it.inTrash && now - it.deletedAt > TRASH_DAYS * DAY }

        fun trashDaysLeft(item: VaultItem, now: Long = System.currentTimeMillis()): Int =
            (TRASH_DAYS - (now - item.deletedAt) / DAY).toInt().coerceIn(0, TRASH_DAYS)
    }
}
