package com.dataguard.vault.data

import org.json.JSONObject
import java.util.UUID

/** The kinds of data the vault protects. */
enum class VaultType { NOTE, PASSWORD, CONTACT, FILE }

/**
 * One protected record. Fields are deliberately generic so a single encrypted
 * store holds notes, passwords, contacts and file references.
 *
 * - NOTE:     title, body
 * - PASSWORD: title (service), username, secret (password)
 * - CONTACT:  title (name), username (phone), body (notes/email)
 * - FILE:     title (display name), body (relative path inside the encrypted file dir)
 */
data class VaultItem(
    val id: String = UUID.randomUUID().toString(),
    val type: VaultType,
    val title: String,
    val username: String = "",
    val secret: String = "",
    val body: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("type", type.name)
        put("title", title)
        put("username", username)
        put("secret", secret)
        put("body", body)
        put("updatedAt", updatedAt)
    }

    companion object {
        fun fromJson(o: JSONObject): VaultItem = VaultItem(
            id = o.getString("id"),
            type = VaultType.valueOf(o.getString("type")),
            title = o.optString("title"),
            username = o.optString("username"),
            secret = o.optString("secret"),
            body = o.optString("body"),
            updatedAt = o.optLong("updatedAt", System.currentTimeMillis()),
        )
    }
}
