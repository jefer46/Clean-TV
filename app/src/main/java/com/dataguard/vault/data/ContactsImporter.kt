package com.dataguard.vault.data

import android.content.Context
import android.provider.ContactsContract

/**
 * Reads the phone's contacts ONCE, on an explicit user action, and returns them
 * as VaultItems ready to be encrypted into the vault. It does not watch, sync, or
 * send anything. The caller must already hold READ_CONTACTS (requested at tap time).
 */
object ContactsImporter {

    fun read(context: Context): List<VaultItem> {
        val resolver = context.contentResolver
        val items = mutableListOf<VaultItem>()

        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
        )
        resolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            projection, null, null,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " COLLATE LOCALIZED ASC"
        )?.use { cursor ->
            val nameCol = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
            val numCol = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
            val seen = HashSet<String>()
            while (cursor.moveToNext()) {
                val name = if (nameCol >= 0) cursor.getString(nameCol) ?: "" else ""
                val number = if (numCol >= 0) cursor.getString(numCol) ?: "" else ""
                val key = "$name|$number"
                if (number.isBlank() || !seen.add(key)) continue
                items.add(
                    VaultItem(
                        type = VaultType.CONTACT,
                        title = name.ifBlank { number },
                        username = number,
                    )
                )
            }
        }
        return items
    }
}
