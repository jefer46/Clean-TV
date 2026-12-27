package com.dataguard.vault.ui

import android.content.Context
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import com.dataguard.vault.data.ContactsImporter
import com.dataguard.vault.data.VaultItem
import com.dataguard.vault.data.VaultStore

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
