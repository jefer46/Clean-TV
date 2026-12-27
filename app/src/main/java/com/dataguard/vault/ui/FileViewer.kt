package com.dataguard.vault.ui

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.dataguard.vault.data.VaultItem
import java.io.File

/**
 * Shows a FILE vault item.
 *
 * - Images are decoded from the decrypted bytes and shown IN-APP, so no
 *   decrypted copy ever touches disk.
 * - Other documents must be handed to an external viewer, which needs a real
 *   file: we write a decrypted copy into a private cache dir that is cleared on
 *   every open and share it read-only through FileProvider.
 */
@Composable
fun FileViewerDialog(
    item: VaultItem,
    bytes: ByteArray?,
    onDismiss: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val isImage = item.secret.startsWith("image/")

    val imageBitmap = remember(item.id) {
        if (isImage && bytes != null) {
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }
                .getOrNull()
        } else null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            if (!isImage) {
                TextButton(enabled = bytes != null, onClick = {
                    bytes?.let { openExternally(context, item, it) }
                }) { Text("Open with…") }
            } else {
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        },
        dismissButton = {
            if (!isImage) TextButton(onClick = onDismiss) { Text("Close") }
        },
        title = { Text(item.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${item.secret} · ${item.username}")
                when {
                    bytes == null -> Text("This file could not be decrypted.")
                    imageBitmap != null -> Image(
                        bitmap = imageBitmap,
                        contentDescription = item.title,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp).padding(top = 8.dp),
                    )
                    isImage -> Text("Image could not be decoded.")
                    else -> Text(
                        "Tap \"Open with…\" to view this document in another app. " +
                            "A temporary decrypted copy is made and cleared on the next open."
                    )
                }
            }
        },
    )
}

private fun openExternally(context: Context, item: VaultItem, bytes: ByteArray) {
    // Clear any previous decrypted copy, then write this one.
    val dir = File(context.cacheDir, "open_cache").apply {
        deleteRecursively(); mkdirs()
    }
    val safeName = item.title.ifBlank { "document" }.replace("/", "_")
    val out = File(dir, safeName)
    out.writeBytes(bytes)

    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", out)
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, item.secret.ifBlank { "application/octet-stream" })
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, "Open with"))
}
