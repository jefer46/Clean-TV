package com.dataguard.vault.security

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Raised when ciphertext is damaged, truncated, or was made with another key. */
class CorruptDataException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * Streaming AES-256-GCM in 64 KB chunks, so large files never sit whole in memory.
 *
 * Layout: 8-byte random nonce prefix, then chunks of [final flag: 1][length: 4][ciphertext + tag].
 * Each nonce is prefix + chunk counter. The flag and the caller's [aad] are authenticated, so
 * reordered, dropped, truncated or swapped data is rejected rather than returned.
 */
object ChunkedCrypto {
    private const val CHUNK = 64 * 1024
    private const val TAG = 16
    private const val PREFIX = 8
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    private fun cipher(
        mode: Int, key: SecretKey, prefix: ByteArray, counter: Int, last: Boolean, aad: ByteArray,
    ): Cipher = Cipher.getInstance(TRANSFORMATION).apply {
        val nonce = ByteBuffer.allocate(12).put(prefix).putInt(counter).array()
        init(mode, key, GCMParameterSpec(TAG * 8, nonce))
        updateAAD(aad)
        updateAAD(byteArrayOf(if (last) 1 else 0))
    }

    /** Closing the returned stream writes the final chunk; it also closes [out]. */
    fun encrypting(out: OutputStream, key: SecretKey, aad: ByteArray): OutputStream =
        object : OutputStream() {
            private val prefix = ByteArray(PREFIX).also { SecureRandom().nextBytes(it) }
            private val buffer = ByteArray(CHUNK)
            private var used = 0
            private var counter = 0
            private var closed = false

            init { out.write(prefix) }

            private fun emit(last: Boolean) {
                val ct = cipher(Cipher.ENCRYPT_MODE, key, prefix, counter, last, aad)
                    .doFinal(buffer, 0, used)
                counter = Math.incrementExact(counter)
                out.write(ByteBuffer.allocate(5).put(if (last) 1 else 0).putInt(ct.size).array())
                out.write(ct)
                used = 0
            }

            override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

            override fun write(b: ByteArray, off: Int, len: Int) {
                var pos = off
                var left = len
                while (left > 0) {
                    if (used == CHUNK) emit(last = false)
                    val n = minOf(left, CHUNK - used)
                    System.arraycopy(b, pos, buffer, used, n)
                    used += n; pos += n; left -= n
                }
            }

            override fun close() {
                if (closed) return
                closed = true
                out.use { emit(last = true); it.flush() }
                buffer.fill(0)
            }
        }

    fun decrypting(input: InputStream, key: SecretKey, aad: ByteArray): InputStream =
        object : InputStream() {
            private val source = DataInputStream(input)
            private val prefix = ByteArray(PREFIX).also { readOrFail(it) }
            private var chunk = ByteArray(0)
            private var pos = 0
            private var counter = 0
            private var done = false

            private fun readOrFail(b: ByteArray) = try {
                source.readFully(b)
            } catch (e: EOFException) {
                throw CorruptDataException("data is truncated", e)
            }

            /** Returns false at the authenticated end of the stream. */
            private fun fill(): Boolean {
                while (pos == chunk.size) {
                    if (done) return false
                    val header = ByteArray(5).also { readOrFail(it) }
                    val last = header[0].toInt() == 1
                    val size = ByteBuffer.wrap(header, 1, 4).int
                    if (size < TAG || size > CHUNK + TAG) throw CorruptDataException("bad chunk size")
                    val ct = ByteArray(size).also { readOrFail(it) }
                    chunk = try {
                        cipher(Cipher.DECRYPT_MODE, key, prefix, counter, last, aad).doFinal(ct)
                    } catch (e: GeneralSecurityException) {
                        throw CorruptDataException("wrong key or damaged data", e)
                    }
                    counter++
                    pos = 0
                    done = last
                }
                return true
            }

            override fun read(): Int = if (fill()) chunk[pos++].toInt() and 0xff else -1

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (len == 0) return 0
                if (!fill()) return -1
                val n = minOf(len, chunk.size - pos)
                System.arraycopy(chunk, pos, b, off, n)
                pos += n
                return n
            }

            override fun close() = source.close()
        }

    fun encrypt(plain: ByteArray, key: SecretKey, aad: ByteArray): ByteArray =
        ByteArrayOutputStream().also { o -> encrypting(o, key, aad).use { it.write(plain) } }.toByteArray()

    fun decrypt(blob: ByteArray, key: SecretKey, aad: ByteArray): ByteArray =
        decrypting(ByteArrayInputStream(blob), key, aad).use { it.readBytes() }
}
