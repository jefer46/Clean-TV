package com.dataguard.vault.ui

import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.dataguard.vault.data.Backup
import com.dataguard.vault.data.SecretClipboard
import com.dataguard.vault.data.VaultItem
import com.dataguard.vault.data.VaultType
import com.dataguard.vault.security.PasswordGenerator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import kotlin.math.roundToInt

@Composable
fun ConfirmDialog(
    title: String, text: String, action: String, onConfirm: () -> Unit, onDismiss: () -> Unit,
    dismiss: String = "Batal",
) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = { Text(text, Modifier.verticalScroll(rememberScrollState())) },
    confirmButton = { TextButton({ onDismiss(); onConfirm() }) { Text(action, color = MaterialTheme.colorScheme.error) } },
    dismissButton = { TextButton(onDismiss) { Text(dismiss) } },
)

/** Shows a note, contact or password. The password stays hidden until asked for. */
@Composable
fun ItemViewer(item: VaultItem, onEdit: () -> Unit, onDismiss: () -> Unit, onCopySecret: (String) -> Unit) {
    var visible by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(item.title.ifBlank { "(tanpa judul)" }) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                if (item.username.isNotBlank()) SelectionContainer { Text(item.username) }
                if (item.body.isNotBlank()) SelectionContainer { Text(item.body) }
                if (item.type == VaultType.PASSWORD) {
                    Text(if (visible) item.secret else "••••••••••", fontFamily = FontFamily.Monospace)
                    Row {
                        TextButton({ visible = !visible }) { Text(if (visible) "Sembunyikan" else "Lihat") }
                        TextButton({ onCopySecret(item.secret); copied = true }) { Text("Salin") }
                    }
                    if (copied) Text(
                        "Disalin. Clipboard dikosongkan dalam ${SecretClipboard.SECONDS} detik.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = { TextButton(onEdit) { Text("Ubah") } },
        dismissButton = { TextButton(onDismiss) { Text("Tutup") } },
    )
}

@Composable
fun ItemEditor(
    item: VaultItem, isNew: Boolean,
    onChange: (VaultItem) -> Unit, onDismiss: () -> Unit, onSave: (VaultItem) -> Unit,
) {
    var generator by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = {}, // a stray tap outside must not throw away typed text
        title = { Text(if (isNew) "${item.type.label} baru" else "Ubah ${item.type.label.lowercase()}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                val titleLabel = when (item.type) {
                    VaultType.PASSWORD -> "Nama layanan"
                    VaultType.CONTACT -> "Nama"
                    else -> "Judul"
                }
                OutlinedTextField(item.title, { onChange(item.copy(title = it)) }, label = { Text(titleLabel) }, singleLine = true)
                when (item.type) {
                    VaultType.PASSWORD -> {
                        OutlinedTextField(item.username, { onChange(item.copy(username = it)) }, label = { Text("Username atau email") }, singleLine = true)
                        SecretField(item.secret, "Password") { onChange(item.copy(secret = it)) }
                        TextButton({ generator = !generator }) { Text("Buat password acak") }
                        if (generator) Generator { onChange(item.copy(secret = it)) }
                    }
                    VaultType.CONTACT -> {
                        OutlinedTextField(
                            item.username, { onChange(item.copy(username = it)) }, label = { Text("Nomor telepon") },
                            singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        )
                        OutlinedTextField(item.body, { onChange(item.copy(body = it)) }, label = { Text("Catatan") })
                    }
                    else -> OutlinedTextField(item.body, { onChange(item.copy(body = it)) }, label = { Text("Isi") }, minLines = 4)
                }
            }
        },
        confirmButton = { TextButton({ onSave(item) }, enabled = item.title.isNotBlank() && (item.type != VaultType.PASSWORD || item.secret.isNotEmpty())) { Text("Simpan") } },
        dismissButton = { TextButton(onDismiss) { Text("Batal") } },
    )
}

@Composable
private fun SecretField(value: String, label: String, error: String? = null, onChange: (String) -> Unit) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value, onChange,
        label = { Text(label) },
        singleLine = true,
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        // Password keyboard type tells keyboards not to learn or suggest the text.
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
        trailingIcon = { TextButton({ visible = !visible }) { Text(if (visible) "Tutup" else "Lihat") } },
    )
}

@Composable
private fun Generator(onPassword: (String) -> Unit) {
    var length by remember { mutableStateOf(20) }
    var symbols by remember { mutableStateOf(true) }
    Column {
        Text("Panjang: $length karakter")
        Slider(length.toFloat(), { length = it.roundToInt() }, valueRange = 12f..40f)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(symbols, { symbols = it })
            Text("Pakai simbol")
        }
        TextButton({ onPassword(PasswordGenerator.generate(length, symbols)) }) { Text("Pakai password baru") }
    }
}

/** Asks for the backup password: twice, with a warning, when [creating]. */
@Composable
fun PasswordDialog(creating: Boolean, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    val short = first.length < Backup.MIN_PASSWORD
    val ready = if (creating) !short && first == second else first.isNotEmpty()
    AlertDialog(
        onDismissRequest = {},
        title = { Text(if (creating) "Kata sandi backup" else "Pulihkan backup") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                Text(
                    if (creating) "Backup hanya bisa dibuka dengan kata sandi ini. Kalau lupa, tidak ada " +
                        "yang bisa memulihkannya. Catat di tempat aman di luar HP ini."
                    else "Masukkan kata sandi yang dipakai saat membuat backup."
                )
                SecretField(
                    first, "Kata sandi",
                    "Minimal ${Backup.MIN_PASSWORD} karakter".takeIf { creating && short && first.isNotEmpty() },
                ) { first = it }
                if (creating) SecretField(
                    second, "Ulangi kata sandi", "Tidak sama".takeIf { second.isNotEmpty() && first != second },
                ) { second = it }
            }
        },
        confirmButton = { TextButton({ onDone(first) }, enabled = ready) { Text(if (creating) "Buat backup" else "Pulihkan") } },
        dismissButton = { TextButton(onDismiss) { Text("Batal") } },
    )
}

private sealed interface Preview {
    data object Loading : Preview
    data object Failed : Preview
    data class Ready(val image: ImageBitmap) : Preview
}

/** Pictures are decoded in memory and shown here; other files go to an app the user has. */
@Composable
fun FileViewer(vm: VaultViewModel, item: VaultItem, onDismiss: () -> Unit) {
    val isImage = item.secret.startsWith("image/")
    val preview by produceState<Preview>(Preview.Loading, item.id) {
        if (!isImage) return@produceState
        value = vm.readFile(item)?.let { bytes ->
            withContext(Dispatchers.Default) { runCatching { decode(bytes) }.getOrNull() }
        }?.let(Preview::Ready) ?: Preview.Failed
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(item.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(item.username)
                if (isImage) when (val p = preview) {
                    Preview.Loading -> CircularProgressIndicator()
                    Preview.Failed -> Text("Gambar tidak bisa ditampilkan.")
                    is Preview.Ready -> Image(p.image, item.title, Modifier.fillMaxWidth().heightIn(max = 480.dp))
                } else Text(
                    "Dokumen dibuka dengan aplikasi lain, jadi aplikasi itu bisa membaca isinya. Salinan " +
                        "sementara dihapus saat Anda kembali ke sini, atau setelah 5 menit."
                )
            }
        },
        confirmButton = {
            if (!isImage || preview == Preview.Failed) {
                TextButton({ onDismiss(); vm.openDocument(item) }) { Text("Buka dengan aplikasi lain") }
            }
        },
        dismissButton = { TextButton(onDismiss) { Text("Tutup") } },
    )
}

/** Decodes at screen size so a large photo cannot exhaust memory. */
private fun decode(bytes: ByteArray): ImageBitmap? {
    val target = 1600
    if (Build.VERSION.SDK_INT >= 28) {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { d, info, _ ->
            d.setTargetSampleSize(sample(info.size.width, info.size.height, target))
        }.asImageBitmap()
    }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val options = BitmapFactory.Options().apply {
        inSampleSize = sample(bounds.outWidth, bounds.outHeight, target)
    }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
}

private fun sample(width: Int, height: Int, target: Int): Int {
    var s = 1
    while (maxOf(width, height) / s > target * 2) s *= 2
    return s
}
