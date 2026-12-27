package com.dataguard.vault.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns

/** Metadata + bytes read from a user-picked file, ready to be encrypted. */
data class PickedFile(
    val displayName: String,
    val mimeType: String,
    val size: Long,
    val bytes: ByteArray,
)

/**
 * Reads a file the user picked through the system document picker, ONCE. The
 * Storage Access Framework grants a temporary read grant for the returned Uri;
 * we copy the bytes immediately and never keep the grant.
 */
object FileImporter {

    /** Soft cap so a huge pick cannot exhaust memory (vault keeps files in one blob). */
    const val MAX_BYTES = 50L * 1024 * 1024 // 50 MB

    sealed interface Result {
        data class Ok(val file: PickedFile) : Result
        data class TooLarge(val size: Long) : Result
        data object Failed : Result
    }

    fun read(context: Context, uri: Uri): Result {
        val resolver = context.contentResolver

        var name = "file"
        var size = -1L
        resolver.query(uri, null, null, null, null)?.use { c ->
            val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
            if (c.moveToFirst()) {
                if (nameIdx >= 0) c.getString(nameIdx)?.let { name = it }
                if (sizeIdx >= 0 && !c.isNull(sizeIdx)) size = c.getLong(sizeIdx)
            }
        }

        if (size in (MAX_BYTES + 1)..Long.MAX_VALUE) return Result.TooLarge(size)

        val mime = resolver.getType(uri) ?: "application/octet-stream"
        return try {
            val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
                ?: return Result.Failed
            if (bytes.size > MAX_BYTES) return Result.TooLarge(bytes.size.toLong())
            Result.Ok(PickedFile(name, mime, if (size >= 0) size else bytes.size.toLong(), bytes))
        } catch (e: Exception) {
            Result.Failed
        }
    }
}
