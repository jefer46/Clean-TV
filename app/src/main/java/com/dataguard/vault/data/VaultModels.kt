package com.dataguard.vault.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class VaultType { NOTE, PASSWORD, CONTACT, FILE }

/**
 * One protected record.
 *
 * - NOTE:     title, body
 * - PASSWORD: title (service), username, secret (password)
 * - CONTACT:  title (name), username (phone), body (notes)
 * - FILE:     title (display name), secret (mime type), username (size), body (blob name)
 *
 * [deletedAt] is 0 for a live item, otherwise the time it went to the trash.
 */
data class VaultItem(
    val id: String = UUID.randomUUID().toString(),
    val type: VaultType,
    val title: String,
    val username: String = "",
    val secret: String = "",
    val body: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
    val deletedAt: Long = 0,
) {
    val inTrash get() = deletedAt > 0

    /** Never matches the password itself, so typing one in the search box reveals nothing. */
    fun matches(query: String): Boolean {
        val q = query.trim()
        if (q.isEmpty()) return true
        val fields = if (type == VaultType.FILE) listOf(title) else listOf(title, username, body)
        return fields.any { it.contains(q, ignoreCase = true) }
    }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("type", type.name).put("title", title).put("username", username)
        .put("secret", secret).put("body", body).put("updatedAt", updatedAt)
        .put("deletedAt", deletedAt)

    companion object {
        fun fromJson(o: JSONObject) = VaultItem(
            id = o.getString("id"),
            type = VaultType.valueOf(o.getString("type")),
            title = o.optString("title"),
            username = o.optString("username"),
            secret = o.optString("secret"),
            body = o.optString("body"),
            updatedAt = o.optLong("updatedAt"),
            deletedAt = o.optLong("deletedAt"),
        )

        fun listToBytes(items: List<VaultItem>): ByteArray =
            JSONArray().apply { items.forEach { put(it.toJson()) } }.toString().toByteArray()

        fun listFromBytes(bytes: ByteArray): List<VaultItem> =
            JSONArray(String(bytes)).let { a -> List(a.length()) { fromJson(a.getJSONObject(it)) } }
    }
}
