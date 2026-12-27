package com.dataguard.vault.data

import com.dataguard.vault.security.ChunkedCrypto
import com.dataguard.vault.security.CorruptDataException
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Password-protected backup that works on any phone: it does not depend on the device key.
 *
 * File: magic, PBKDF2 iterations, salt, then a [ChunkedCrypto] stream holding the item list
 * followed by every file's contents. The header is authenticated along with the data.
 */
object Backup {
    const val MIN_PASSWORD = 10
    private val MAGIC = "DGBACKUP1".toByteArray()
    private const val ITERATIONS = 600_000
    private const val MAX_ITERATIONS = 5_000_000

    private fun derive(password: CharArray, salt: ByteArray, iterations: Int): SecretKey {
        val spec = PBEKeySpec(password, salt, iterations, 256)
        try {
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            return SecretKeySpec(factory.generateSecret(spec).encoded, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    private fun header(iterations: Int, salt: ByteArray) =
        MAGIC + java.nio.ByteBuffer.allocate(4).putInt(iterations).array() + salt

    fun write(store: VaultStore, out: OutputStream, password: CharArray, iterations: Int = ITERATIONS): Int {
        val items = store.load()
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val header = header(iterations, salt)
        out.write(header)
        DataOutputStream(ChunkedCrypto.encrypting(out, derive(password, salt, iterations), header)).use { data ->
            val list = VaultItem.listToBytes(items)
            data.writeInt(list.size)
            data.write(list)
            val buf = ByteArray(64 * 1024)
            items.filter { it.type == VaultType.FILE }.forEach { item ->
                store.openBlob(item.body).use { input ->
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        if (n > 0) { data.writeInt(n); data.write(buf, 0, n) }
                    }
                }
                data.writeInt(0) // end of this file
            }
        }
        return items.size
    }

    private fun open(input: InputStream, password: CharArray): DataInputStream {
        val raw = DataInputStream(input)
        val start = ByteArray(MAGIC.size + 4 + 16)
        try {
            raw.readFully(start)
        } catch (e: EOFException) {
            throw NotABackupException()
        }
        if (!start.copyOf(MAGIC.size).contentEquals(MAGIC)) throw NotABackupException()
        val iterations = java.nio.ByteBuffer.wrap(start, MAGIC.size, 4).int
        if (iterations !in 1..MAX_ITERATIONS) throw NotABackupException()
        val salt = start.copyOfRange(MAGIC.size + 4, start.size)
        return DataInputStream(ChunkedCrypto.decrypting(raw, derive(password, salt, iterations), start))
    }

    /** Reads the whole backup, handing each file's contents to [onFile] in order. */
    private fun read(
        input: InputStream, password: CharArray, onFile: (VaultItem, InputStream) -> Unit,
    ): List<VaultItem> = open(input, password).use { data ->
        try {
            val size = data.readInt()
            if (size < 0) throw CorruptDataException("bad item list")
            val list = data.readNBytesCompat(size)
            val items = VaultItem.listFromBytes(list)
            items.filter { it.type == VaultType.FILE }.forEach { item ->
                val part = PartStream(data)
                onFile(item, part)
                part.drain()
            }
            if (data.read() != -1) throw CorruptDataException("unexpected trailing data")
            items
        } catch (e: EOFException) {
            throw CorruptDataException("backup is truncated", e)
        }
    }

    /** Proves a finished backup can be decrypted from start to end. Returns the item count. */
    fun verify(input: InputStream, password: CharArray): Int = read(input, password) { _, _ -> }.size

    /**
     * Merges a backup into [store]. When both sides have an item, the newer one wins, so restoring an
     * old backup never undoes later edits. Nothing changes unless the whole backup reads correctly.
     */
    fun restore(store: VaultStore, input: InputStream, password: CharArray): Int {
        val written = mutableMapOf<String, String>() // item id -> new blob name
        try {
            val incoming = read(input, password) { item, content ->
                written[item.id] = store.writeBlob(content).first
            }.map { item -> written[item.id]?.let { item.copy(body = it) } ?: item }
            var added = 0
            val result = store.update { current ->
                val byId = LinkedHashMap(current.associateBy { it.id })
                incoming.forEach { item ->
                    val mine = byId[item.id]
                    if (mine == null || item.updatedAt > mine.updatedAt) { byId[item.id] = item; added++ }
                }
                byId.values.toList()
            }
            val used = result.map { it.body }.toSet()
            written.values.filter { it !in used }.forEach(store::deleteBlob)
            return added
        } catch (e: Exception) {
            written.values.forEach(store::deleteBlob)
            throw e
        }
    }

    class NotABackupException : java.io.IOException("not a DataGuard backup")

    private fun InputStream.readNBytesCompat(size: Int): ByteArray {
        // Grow as data arrives, so a damaged length cannot demand a huge allocation up front.
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        var left = size
        while (left > 0) {
            val n = read(buf, 0, minOf(left, buf.size))
            if (n < 0) throw EOFException()
            out.write(buf, 0, n)
            left -= n
        }
        return out.toByteArray()
    }

    /** One file's contents: length-prefixed pieces ended by a zero length. */
    private class PartStream(private val data: DataInputStream) : InputStream() {
        private var left = 0
        private var ended = false

        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xff
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (left == 0 && !ended) {
                left = data.readInt()
                if (left < 0) throw CorruptDataException("bad file piece")
                if (left == 0) ended = true
            }
            if (ended) return -1
            val n = data.read(b, off, minOf(len, left))
            if (n < 0) throw EOFException()
            left -= n
            return n
        }

        fun drain() { val buf = ByteArray(64 * 1024); while (read(buf) >= 0) Unit }
    }
}
