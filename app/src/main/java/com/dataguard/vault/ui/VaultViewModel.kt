package com.dataguard.vault.ui

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import com.dataguard.vault.data.ContactsImporter
import com.dataguard.vault.data.FileImporter
import com.dataguard.vault.data.VaultItem
import com.dataguard.vault.data.VaultStore
import com.dataguard.vault.data.VaultType

/**
 * Holds the decrypted item list for the unlocked session. Everything is kept only
 * in memory here; the encrypted source of truth is [VaultStore]. When the app
 * re-locks and the process is backgrounded, this state is dropped.
 */
class VaultViewModel : ViewModel() {

    private var store: VaultStore? = null
    private val _items = mutableStateOf<List<VaultItem>>(emptyList())

    private fun store(context: Context): VaultStore =
        store ?: VaultStore(context).also { store = it; _items.value = it.load() }

    fun items(context: Context): State<List<VaultItem>> {
        store(context) // ensures loaded
        return _items
    }

    fun save(context: Context, item: VaultItem) {
        store(context).upsert(item)
        _items.value = store(context).load()
    }

    fun delete(context: Context, id: String) {
        store(context).delete(id)
        _items.value = store(context).load()
    }

    /** Result of a file import, surfaced to the UI as a one-shot message. */
    val lastMessage = mutableStateOf<String?>(null)

    /** After a successful import, the source the UI may offer to delete. */
    val pendingDeleteOriginal = mutableStateOf<PendingOriginal?>(null)

    data class PendingOriginal(val uri: Uri, val name: String)

    /**
     * Encrypts a picked file into its own blob and records a FILE item.
     * For a FILE item: title = display name, secret = mime type,
     * username = human-readable size, body = encrypted blob name.
     */
    fun importFile(context: Context, uri: Uri) {
        when (val r = FileImporter.read(context, uri)) {
            is FileImporter.Result.Ok -> {
                val s = store(context)
                val blobName = s.writeBlob(r.file.displayName, r.file.bytes)
                s.upsert(
                    VaultItem(
                        type = VaultType.FILE,
                        title = r.file.displayName,
                        secret = r.file.mimeType,
                        username = humanSize(r.file.size),
                        body = blobName,
                    )
                )
                _items.value = s.load()
                lastMessage.value = "Added \"${r.file.displayName}\" to the vault"
                pendingDeleteOriginal.value = PendingOriginal(uri, r.file.displayName)
            }
            is FileImporter.Result.TooLarge ->
                lastMessage.value = "File too large (${humanSize(r.size)}); limit is 50 MB"
            FileImporter.Result.Failed ->
                lastMessage.value = "Could not read that file"
        }
    }

    /**
     * Best-effort deletion of the original the user just imported, via the
     * Storage Access Framework. Succeeds only when the source provider allows
     * delete on the granted uri; otherwise reports so the user deletes manually.
     */
    fun deleteOriginal(context: Context, uri: Uri) {
        val ok = try {
            android.provider.DocumentsContract.deleteDocument(context.contentResolver, uri)
        } catch (e: Exception) {
            false
        }
        lastMessage.value = if (ok) {
            "Original deleted from device"
        } else {
            "Couldn't delete the original automatically — please remove it from your gallery/files app"
        }
        pendingDeleteOriginal.value = null
    }

    /** Decrypts a FILE item's blob into memory for viewing/opening. */
    fun readFileBytes(context: Context, item: VaultItem): ByteArray? = try {
        if (item.body.isBlank()) null else store(context).readBlob(item.body)
    } catch (e: Exception) {
        null
    }

    private fun humanSize(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "%.0f KB".format(bytes / 1024.0)
        else -> "%.1f MB".format(bytes / (1024.0 * 1024))
    }

    fun importContacts(context: Context) {
        val s = store(context)
        val existingNumbers = _items.value
            .filter { it.type.name == "CONTACT" }
            .map { it.username }
            .toHashSet()
        ContactsImporter.read(context)
            .filter { it.username !in existingNumbers }
            .forEach { s.upsert(it) }
        _items.value = s.load()
    }
}
