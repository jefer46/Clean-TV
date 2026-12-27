package com.dataguard.vault

import com.dataguard.vault.data.Backup
import com.dataguard.vault.data.VaultItem
import com.dataguard.vault.data.VaultStore
import com.dataguard.vault.data.VaultType
import com.dataguard.vault.security.ChunkedCrypto
import com.dataguard.vault.security.CorruptDataException
import com.dataguard.vault.security.PasswordGenerator
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import javax.crypto.KeyGenerator
import kotlin.random.Random

class VaultTest {
    @get:Rule val tmp = TemporaryFolder()
    private val key = newKey()
    private val aad = "x".toByteArray()
    private val pass = "kata-sandi-panjang"

    private fun newKey() = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private fun store(dir: File = tmp.newFolder()) = VaultStore(dir, key).apply { initialise() }
    private fun note(title: String, body: String = "") = VaultItem(type = VaultType.NOTE, title = title, body = body)
    private fun VaultStore.addFile(name: String, bytes: ByteArray): VaultItem {
        val item = VaultItem(type = VaultType.FILE, title = name, body = writeBlob(bytes.inputStream()).first)
        update { it + item }
        return item
    }
    private fun VaultStore.backup() =
        ByteArrayOutputStream().also { Backup.write(this, it, pass.toCharArray(), 1000) }.toByteArray()

    @Test fun `encrypts and decrypts around chunk edges`() {
        for (size in listOf(0, 1, 65535, 65536, 65537, 131072, 300_000)) {
            val data = Random.nextBytes(size)
            assertArrayEquals(data, ChunkedCrypto.decrypt(ChunkedCrypto.encrypt(data, key, aad), key, aad))
        }
    }

    @Test fun `rejects tampering truncation wrong key and swapped context`() {
        val blob = ChunkedCrypto.encrypt(Random.nextBytes(200_000), key, aad)
        for (i in listOf(0, 8, 10, 500, 70_000, blob.size - 1)) {
            val bad = blob.copyOf().also { it[i] = (it[i].toInt() xor 1).toByte() }
            assertThrows(CorruptDataException::class.java) { ChunkedCrypto.decrypt(bad, key, aad) }
        }
        val firstChunkOnly = blob.copyOf(8 + 5 + 65536 + 16)
        for (cut in listOf(firstChunkOnly, blob.copyOf(blob.size - 1), blob.copyOf(3))) {
            assertThrows(CorruptDataException::class.java) { ChunkedCrypto.decrypt(cut, key, aad) }
        }
        assertThrows(CorruptDataException::class.java) { ChunkedCrypto.decrypt(blob, newKey(), aad) }
        assertThrows(CorruptDataException::class.java) { ChunkedCrypto.decrypt(blob, key, "y".toByteArray()) }
    }

    @Test fun `a damaged index is never replaced by an empty vault`() {
        val dir = tmp.newFolder()
        val s = store(dir)
        s.update { it + note("a") }
        listOf("index", "index.bak").forEach { File(dir, it).writeBytes(ByteArray(50)) }
        assertThrows(CorruptDataException::class.java) { s.load() }
        assertThrows(CorruptDataException::class.java) { s.update { it + note("b") } }
        assertArrayEquals(ByteArray(50), File(dir, "index").readBytes())
    }

    @Test fun `missing index is an error and previous copy is used when one is damaged`() {
        val dir = tmp.newFolder()
        val s = store(dir)
        s.update { it + note("a") }
        s.update { it + note("b") }
        File(dir, "index").writeBytes(ByteArray(50))
        assertEquals(listOf("a"), s.load().map { it.title })
        s.update { it + note("c") }
        File(dir, "index").delete()
        assertEquals("the good previous copy survived", listOf("a"), s.load().map { it.title })
        File(dir, "index.bak").delete()
        assertThrows(CorruptDataException::class.java) { s.load() }
    }

    @Test fun `nothing readable reaches the disk`() {
        val dir = tmp.newFolder()
        val s = store(dir)
        s.update { it + note("RAHASIA1") }
        s.addFile("RAHASIA2", "RAHASIA3".repeat(9000).toByteArray())
        s.saveDraft(note("RAHASIA4"))
        val all = dir.walk().filter { it.isFile }.map { String(it.readBytes(), Charsets.ISO_8859_1) + it.name }
        assertTrue(all.none { "RAHASIA" in it })
    }

    @Test fun `deleting an item removes its file and drafts are taken once`() {
        val dir = tmp.newFolder()
        val s = store(dir)
        val f = s.addFile("foto", byteArrayOf(1, 2))
        s.update { l -> l.filterNot { it.id == f.id } }
        assertEquals(0, File(dir, "blobs").list()!!.size)
        s.saveDraft(note("draf"))
        assertEquals("draf", s.takeDraft()?.title)
        assertNull(s.takeDraft())
    }

    @Test fun `oversized file leaves nothing behind`() {
        val dir = tmp.newFolder()
        val s = store(dir)
        assertThrows(VaultStore.TooLargeException::class.java) { s.writeBlob(ByteArray(100).inputStream(), 99) }
        assertEquals(0, File(dir, "blobs").list()!!.size)
    }

    @Test fun `backup restores everything on a phone with another key`() {
        val s = store()
        s.update { it + note("catatan", "isi 😀") }
        val files = listOf(ByteArray(0), Random.nextBytes(3), Random.nextBytes(500_000))
        files.forEachIndexed { i, b -> s.addFile("f$i", b) }
        val backup = s.backup()
        assertEquals(4, Backup.verify(backup.inputStream(), pass.toCharArray()))

        val other = VaultStore(tmp.newFolder(), newKey()).apply { initialise() }
        assertEquals(4, Backup.restore(other, backup.inputStream(), pass.toCharArray()))
        val items = other.load().associateBy { it.title }
        assertEquals("isi 😀", items["catatan"]!!.body)
        files.forEachIndexed { i, b -> assertArrayEquals(b, other.openBlob(items["f$i"]!!.body).use { it.readBytes() }) }
    }

    @Test fun `bad backups change nothing`() {
        val s = store()
        s.addFile("f", Random.nextBytes(200_000))
        val backup = s.backup()
        val dir = tmp.newFolder()
        val target = store(dir)
        assertThrows(CorruptDataException::class.java) { Backup.restore(target, backup.inputStream(), "salah-salah".toCharArray()) }
        assertThrows(CorruptDataException::class.java) { Backup.restore(target, backup.copyOf(backup.size - 9).inputStream(), pass.toCharArray()) }
        assertThrows(Backup.NotABackupException::class.java) { Backup.restore(target, ByteArray(99).inputStream(), pass.toCharArray()) }
        assertTrue(target.load().isEmpty())
        assertEquals(0, File(dir, "blobs").list()!!.size)
    }

    @Test fun `restoring an old backup keeps newer edits`() {
        val s = store()
        val old = note("lama").copy(updatedAt = 1)
        val file = s.addFile("f", byteArrayOf(7))
        s.update { it + old }
        val backup = s.backup()
        s.update { l -> l.map { if (it.id == old.id) it.copy(title = "baru", updatedAt = 2) else it } }
        assertEquals(0, Backup.restore(s, backup.inputStream(), pass.toCharArray()))
        assertNotNull(s.load().find { it.title == "baru" })
        assertArrayEquals(byteArrayOf(7), s.openBlob(file.body).use { it.readBytes() })
    }

    @Test fun `trash expires after thirty days`() {
        val day = 86_400_000L
        val now = 100 * day
        val fresh = note("a").copy(deletedAt = now - 29 * day)
        val stale = note("b").copy(deletedAt = now - 31 * day)
        assertEquals(listOf("a", "c"), VaultStore.withoutExpiredTrash(listOf(fresh, stale, note("c")), now).map { it.title })
        assertEquals(1, VaultStore.trashDaysLeft(fresh, now))
    }

    @Test fun `search finds text but not passwords`() {
        val p = VaultItem(type = VaultType.PASSWORD, title = "Gmail", username = "budi", secret = "hunter2")
        assertTrue(p.matches("GMA") && p.matches("budi") && p.matches(" "))
        assertFalse(p.matches("hunter2"))
    }

    @Test fun `generated passwords have every kind and never repeat`() {
        val made = List(500) { PasswordGenerator.generate(12) }
        assertEquals(500, made.toSet().size)
        assertTrue(made.all { p -> p.length == 12 && p.any(Char::isLowerCase) && p.any(Char::isUpperCase) && p.any(Char::isDigit) && p.any { !it.isLetterOrDigit() } })
        assertTrue(PasswordGenerator.generate(40, symbols = false).all { it.isLetterOrDigit() })
    }
}
