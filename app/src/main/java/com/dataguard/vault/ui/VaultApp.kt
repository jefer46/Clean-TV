package com.dataguard.vault.ui

import android.widget.Toast
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

class Pickers(val files: () -> Unit, val backupTarget: () -> Unit, val backupSource: () -> Unit)

private val light = lightColorScheme(
    primary = Color(0xFF00695C), onPrimary = Color.White,
    primaryContainer = Color(0xFFB2DFDB), onPrimaryContainer = Color(0xFF00201C),
    secondaryContainer = Color(0xFFCCE8E4), onSecondaryContainer = Color(0xFF05201D),
)
private val dark = darkColorScheme(
    primary = Color(0xFF80CBC4), onPrimary = Color(0xFF003731),
    primaryContainer = Color(0xFF005048), onPrimaryContainer = Color(0xFFB2DFDB),
    secondaryContainer = Color(0xFF334B48), onSecondaryContainer = Color(0xFFCCE8E4),
)

@Composable
fun VaultApp(vm: VaultViewModel, pickers: Pickers, onUnlock: () -> Unit) {
    val context = LocalContext.current
    val message = vm.message
    LaunchedEffect(message) {
        if (message != null) {
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            vm.message = null
        }
    }
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) dark else light) {
        Surface(Modifier.fillMaxSize()) {
            when (vm.phase) {
                Phase.OPEN -> VaultScreens(vm, pickers)
                Phase.BROKEN -> BrokenScreen(vm)
                else -> LockScreen(vm, onUnlock)
            }
        }
    }
}

@Composable
private fun Centered(content: @Composable () -> Unit) = Column(
    Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    horizontalAlignment = Alignment.CenterHorizontally,
) { content() }

@Composable
private fun LockScreen(vm: VaultViewModel, onUnlock: () -> Unit) = Centered {
    Icon(Icons.Filled.Lock, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
    Text("DataGuard", style = MaterialTheme.typography.headlineMedium)
    Text(vm.gateMessage ?: "Brankas terkunci", textAlign = TextAlign.Center)
    if (vm.phase == Phase.OPENING) CircularProgressIndicator()
    else Button(onClick = onUnlock) { Text("Buka") }
}

@Composable
private fun BrokenScreen(vm: VaultViewModel) = Centered {
    var confirm by remember { mutableStateOf(false) }
    Text("Brankas tidak bisa dibuka", style = MaterialTheme.typography.headlineSmall)
    Text(vm.gateMessage.orEmpty(), textAlign = TextAlign.Center)
    TextButton(onClick = { confirm = true }) { Text("Hapus dan buat brankas baru") }
    if (confirm) ConfirmDialog(
        title = "Hapus brankas lama?",
        text = "Semua data di brankas lama akan hilang permanen.",
        action = "Hapus",
        onConfirm = vm::resetBroken,
        onDismiss = { confirm = false },
    )
}
