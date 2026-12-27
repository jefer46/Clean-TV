package com.dataguard.vault.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.security.keystore.UserNotAuthenticatedException
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.dataguard.vault.data.AppScanner
import com.dataguard.vault.data.Backup
import com.dataguard.vault.data.ContactsImporter
import com.dataguard.vault.data.KeyLostException
import com.dataguard.vault.data.MigrationException
import com.dataguard.vault.data.ScannedApp
import com.dataguard.vault.data.SharedDocuments
import com.dataguard.vault.data.VaultItem
import com.dataguard.vault.data.VaultSession
import com.dataguard.vault.data.VaultStore
import com.dataguard.vault.data.VaultType
import com.dataguard.vault.security.CorruptDataException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

enum class Phase { LOCKED, OPENING, OPEN, BROKEN }

/** Something chosen in a system picker. The vault locks meanwhile, so it waits for the unlock. */
sealed interface Picked {
    data class Files(val uris: List<Uri>) : Picked
    data class BackupTarget(val uri: Uri) : Picked
    data class BackupSource(val uri: Uri) : Picked
}

data class Imported(val uri: Uri, val name: String, val blob: String)

/**
 * State of the unlocked session. [lock] drops the key and every decrypted item, so while the app is
 * locked nothing here holds vault contents.
 */
class VaultViewModel(app: Application) : AndroidViewModel(app) {
    private val context: Context get() = getApplication()
    private val session = VaultSession(app)
    private val prefs = app.getSharedPreferences("state", Context.MODE_PRIVATE)
    private val queue = Mutex()
    private var store: VaultStore? = null

    var phase by mutableStateOf(Phase.LOCKED); private set
    var gateMessage by mutableStateOf<String?>(null)
    var items by mutableStateOf<List<VaultItem>>(emptyList()); private set
    var busy by mutableStateOf<String?>(null); private set
    var message by mutableStateOf<String?>(null)
    var picked by mutableStateOf<Picked?>(null)
    var originals by mutableStateOf<List<Imported>>(emptyList())
    var editing by mutableStateOf<VaultItem?>(null)
    var documentToOpen by mutableStateOf<Pair<File, String>?>(null)
    var apps by mutableStateOf<List<ScannedApp>?>(null); private set
    var lastBackup by mutableStateOf(prefs.getLong("lastBackup", 0)); private set

    val changedSinceBackup get() = items.any { it.updatedAt > lastBackup }

    fun unlock(onNotAuthenticated: () -> Unit) {
        if (phase == Phase.OPENING || phase == Phase.OPEN) return
        phase = Phase.OPENING
        gateMessage = null
        viewModelScope.launch {
            try {
                val (opened, loaded) = withContext(Dispatchers.IO) {
                    val o = session.open()
                    o to o.store.update { VaultStore.withoutExpiredTrash(it) }
                }
                if (phase != Phase.OPENING) return@launch // locked again meanwhile
                store = opened.store
                items = loaded
                editing = opened.store.takeDraft()
                phase = Phase.OPEN
                if (opened.unreadableOldFiles > 0) {
                    message = "${opened.unreadableOldFiles} file dari versi lama tidak bisa dibaca"
                }
            } catch (e: UserNotAuthenticatedException) {
                phase = Phase.LOCKED
                onNotAuthenticated()
            } catch (e: KeyLostException) {
                broken(
                    "Kunci brankas di HP ini sudah tidak ada, biasanya karena kunci layar pernah " +
                        "dimatikan. Isi brankas lama tidak bisa dibuka lagi. Buat brankas baru, " +
                        "lalu pulihkan dari backup."
                )
            } catch (e: CorruptDataException) {
                broken("Data brankas rusak dan tidak bisa dibaca. Tidak ada yang ditimpa. Kalau punya backup, buat brankas baru lalu pulihkan.")
            } catch (e: MigrationException) {
                broken("Data dari versi lama tidak bisa dibaca. Data lama tidak diubah.")
            } catch (e: Exception) {
                phase = Phase.LOCKED
                gateMessage = "Gagal membuka brankas: ${e.message}"
            }
        }
    }

    private fun broken(text: String) {
        phase = Phase.BROKEN
        gateMessage = text
    }

    fun resetBroken() {
        if (phase != Phase.BROKEN) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { session.reset() }
            phase = Phase.LOCKED
            gateMessage = "Brankas baru siap dibuat. Tekan Buka."
        }
    }

    fun lock() {
        if (phase == Phase.BROKEN) return
        editing?.let { draft -> runCatching { store?.saveDraft(draft) } }
        store = null
        items = emptyList()
        editing = null
        originals = emptyList()
        apps = null
        phase = Phase.LOCKED
    }

    /** Runs [block] off the main thread, one at a time, and shows its result only if still unlocked. */
    private fun work(label: String?, block: (VaultStore) -> String?) {
        val current = store ?: return
        viewModelScope.launch {
            queue.withLock {
                busy = label
                try {
                    val text = withContext(Dispatchers.IO) { block(current) }
                    if (store === current) items = withContext(Dispatchers.IO) { current.load() }
                    if (text != null) message = text
                } catch (e: Exception) {
                    message = "Gagal: ${e.message ?: e.javaClass.simpleName}"
                } finally {
                    busy = null
                }
            }
        }
    }

    fun save(item: VaultItem) = work(null) { s ->
        val saved = item.copy(updatedAt = System.currentTimeMillis())
        s.update { list -> list.filterNot { it.id == item.id } + saved }
        "Tersimpan"
    }

    fun setTrashed(item: VaultItem, trashed: Boolean) = work(null) { s ->
        val now = System.currentTimeMillis()
        s.update { list ->
            list.map { if (it.id == item.id) it.copy(deletedAt = if (trashed) now else 0, updatedAt = now) else it }
        }
        if (trashed) "Dipindahkan ke sampah" else "Dipulihkan"
    }

    fun deleteForever(ids: Set<String>) = work(null) { s ->
        s.update { list -> list.filterNot { it.inTrash && it.id in ids } }
        "Dihapus permanen"
    }

    fun importContacts() = work("Mengimpor kontak…") { s ->
        var added = 0
        val found = ContactsImporter.read(context)
        s.update { list ->
            val known = list.filter { it.type == VaultType.CONTACT }.map { it.title to it.username }.toSet()
            list + found.filter { (it.title to it.username) !in known }.also { added = it.size }
        }
        "$added kontak ditambahkan"
    }

    fun importFiles(uris: List<Uri>) = work("Mengenkripsi file…") { s ->
        val done = mutableListOf<Imported>()
        val failed = mutableListOf<String>()
        for (uri in uris) {
            var name = "file"
            try {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { if (it.moveToFirst()) it.getString(0)?.let { n -> name = n } }
                val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
                val input = context.contentResolver.openInputStream(uri) ?: throw IOException("tidak bisa dibuka")
                val (blob, size) = input.use { s.writeBlob(it, MAX_FILE) }
                s.update {
                    it + VaultItem(
                        type = VaultType.FILE, title = name, secret = mime, username = humanSize(size), body = blob,
                    )
                }
                done += Imported(uri, name, blob)
            } catch (e: VaultStore.TooLargeException) {
                failed += "$name (lebih dari 100 MB)"
            } catch (e: Exception) {
                failed += name
            }
        }
        if (store === s) originals = done
        if (failed.isEmpty()) "${done.size} file masuk brankas" else "Gagal: ${failed.joinToString()}"
    }

    /** Deletes originals, each only after its vault copy was read back in full. */
    fun deleteOriginals(list: List<Imported>) = work("Memeriksa salinan…") { s ->
        val kept = list.filterNot { original ->
            try {
                s.openBlob(original.blob).use { input ->
                    val buf = ByteArray(64 * 1024)
                    while (input.read(buf) >= 0) Unit
                }
                DocumentsContract.deleteDocument(context.contentResolver, original.uri)
            } catch (e: Exception) {
                false
            }
        }
        if (kept.isEmpty()) "File asli dihapus"
        else "Tidak bisa dihapus otomatis, hapus sendiri dari galeri: ${kept.joinToString { it.name }}"
    }

    suspend fun readFile(item: VaultItem): ByteArray? = withContext(Dispatchers.IO) {
        try {
            store?.openBlob(item.body)?.use { it.readBytes() }
        } catch (e: Exception) {
            null
        }
    }

    fun openDocument(item: VaultItem) = work("Menyiapkan dokumen…") { s ->
        documentToOpen = SharedDocuments.prepare(context, item.title, s.openBlob(item.body)) to item.secret
        null
    }

    fun backup(uri: Uri, password: String) = work("Membuat backup, jangan tutup aplikasi…") { s ->
        val started = System.currentTimeMillis()
        try {
            val out = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("file tidak bisa ditulis")
            val written = out.buffered().use { Backup.write(s, it, password.toCharArray()) }
            val input = context.contentResolver.openInputStream(uri) ?: throw IOException("file tidak bisa dibaca")
            val read = input.buffered().use { Backup.verify(it, password.toCharArray()) }
            if (read != written) throw IOException("hasil backup tidak cocok")
            prefs.edit().putLong("lastBackup", started).apply()
            lastBackup = started
            "Backup selesai dan sudah diperiksa ($read item)"
        } catch (e: Exception) {
            discardBackup(uri)
            throw e
        }
    }

    fun discardBackup(uri: Uri) {
        runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
    }

    fun restore(uri: Uri, password: String) = work("Memulihkan backup, jangan tutup aplikasi…") { s ->
        try {
            val input = context.contentResolver.openInputStream(uri) ?: throw IOException("file tidak bisa dibaca")
            val count = input.buffered().use { Backup.restore(s, it, password.toCharArray()) }
            "$count item dipulihkan"
        } catch (e: Backup.NotABackupException) {
            "Ini bukan file backup DataGuard"
        } catch (e: CorruptDataException) {
            "Kata sandi salah atau file backup rusak. Tidak ada yang diubah."
        }
    }

    fun scanApps() {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { AppScanner.scan(context) }
            if (phase == Phase.OPEN) apps = result
        }
    }

    private fun humanSize(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "%.0f KB".format(bytes / 1024.0)
        else -> "%.1f MB".format(bytes / (1024.0 * 1024))
    }

    private companion object { const val MAX_FILE = 100L * 1024 * 1024 }
}
