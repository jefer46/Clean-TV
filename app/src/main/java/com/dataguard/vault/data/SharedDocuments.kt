package com.dataguard.vault.data

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import androidx.core.content.FileProvider
import java.io.File
import java.io.InputStream

private val main = Handler(Looper.getMainLooper())

/** Short-lived readable copies for other apps' document viewers. */
object SharedDocuments {
    private const val LIFETIME_MS = 5 * 60 * 1000L
    private fun dir(context: Context) = File(context.cacheDir, "open_cache")

    fun prepare(context: Context, name: String, content: InputStream): File {
        clear(context)
        val safe = name.replace(Regex("[\\\\/:\\x00-\\x1f]"), "_").trimStart('.').takeLast(100)
        val file = File(dir(context).apply { mkdirs() }, safe.ifBlank { "dokumen" })
        content.use { input -> file.outputStream().use { input.copyTo(it) } }
        val app = context.applicationContext
        main.postDelayed({ clear(app) }, LIFETIME_MS)
        return file
    }

    /** False when no installed app can open this kind of file. */
    fun view(context: Context, file: File, mime: String): Boolean {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, mime.ifBlank { "application/octet-stream" })
            // A separate task: otherwise opening DataGuard again would show the document, not the lock.
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            true
        } catch (e: ActivityNotFoundException) {
            clear(context)
            false
        }
    }

    fun clear(context: Context) { dir(context).deleteRecursively() }
}

/** Copies a password, hidden from the clipboard preview, and empties the clipboard later. */
object SecretClipboard {
    const val SECONDS = 30
    private var pending: Runnable? = null

    fun copy(context: Context, secret: String) {
        val clipboard = context.applicationContext.getSystemService(ClipboardManager::class.java)
        val clip = ClipData.newPlainText("DataGuard", secret)
        clip.description.extras = PersistableBundle().apply {
            putBoolean("android.content.extra.IS_SENSITIVE", true)
        }
        clipboard.setPrimaryClip(clip)
        pending?.let(main::removeCallbacks)
        pending = Runnable {
            if (android.os.Build.VERSION.SDK_INT >= 28) clipboard.clearPrimaryClip()
            else clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
        }.also { main.postDelayed(it, SECONDS * 1000L) }
    }
}
