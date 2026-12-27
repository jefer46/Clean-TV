package com.dataguard.vault.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dataguard.vault.data.VaultType

/** Root composable: shows the lock screen until [unlocked], then the vault. */
@Composable
fun VaultApp(
    unlocked: Boolean,
    gateMessage: String?,
    onUnlockRequested: () -> Unit,
) {
    MaterialTheme {
        if (!unlocked) {
            LockScreen(message = gateMessage, onUnlock = onUnlockRequested)
        } else {
            VaultHome()
        }
    }
}

@Composable
private fun LockScreen(message: String?, onUnlock: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Filled.Lock, contentDescription = null)
            Text("DataGuard", style = MaterialTheme.typography.headlineMedium)
            Text(
                message ?: "Vault locked",
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(24.dp),
            )
            Button(onClick = onUnlock) { Text("Unlock") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VaultHome(vm: VaultViewModel = viewModel()) {
    val context = LocalContext.current
    var filter by remember { mutableStateOf<VaultType?>(null) }
    var editing by remember { mutableStateOf<EditTarget?>(null) }
    var viewingFile by remember { mutableStateOf<com.dataguard.vault.data.VaultItem?>(null) }

    // Ask for READ_CONTACTS only when the user taps import; import on grant.
    val contactsPermission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted -> if (granted) vm.importContacts(context) }

    // System document picker; no storage permission needed (SAF grants per-pick).
    val filePicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) vm.importFile(context, uri) }

    // One-shot messages from imports (toast-style).
    val message by vm.lastMessage
    androidx.compose.runtime.LaunchedEffect(message) {
        message?.let {
            android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_SHORT).show()
            vm.lastMessage.value = null
        }
    }

    val requestImport: () -> Unit = {
        val has = androidx.core.content.ContextCompat.checkSelfPermission(
            context, android.Manifest.permission.READ_CONTACTS
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (has) vm.importContacts(context)
        else contactsPermission.launch(android.Manifest.permission.READ_CONTACTS)
    }

    val items by vm.items(context)
    val shown = items.filter { filter == null || it.type == filter }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Your Vault") }) },
        floatingActionButton = {
            FloatingActionButton(onClick = {
                // FILE items are created by the picker, not the text editor.
                val type = filter?.takeIf { it != VaultType.FILE } ?: VaultType.NOTE
                editing = EditTarget(type = type)
            }) { Icon(Icons.Filled.Add, contentDescription = "Add") }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            CategoryRow(
                selected = filter,
                onSelect = { filter = it },
                onImportContacts = requestImport,
                onAddFile = {
                    // Offer common photo + document types; "*/*" keeps it open.
                    filePicker.launch(arrayOf("image/*", "application/pdf", "*/*"))
                },
            )
            LazyColumn(
                Modifier.fillMaxSize().padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(shown, key = { it.id }) { item ->
                    VaultRow(
                        item = item,
                        onClick = {
                            if (item.type == VaultType.FILE) viewingFile = item
                            else editing = EditTarget.from(item)
                        },
                        onDelete = { vm.delete(context, item.id) },
                    )
                }
            }
        }
    }

    editing?.let { target ->
        ItemEditorDialog(
            target = target,
            onDismiss = { editing = null },
            onSave = { saved -> vm.save(context, saved); editing = null },
        )
    }

    viewingFile?.let { item ->
        val bytes = remember(item.id) { vm.readFileBytes(context, item) }
        FileViewerDialog(
            item = item,
            bytes = bytes,
            onDismiss = { viewingFile = null },
        )
    }

    val pendingDelete by vm.pendingDeleteOriginal
    pendingDelete?.let { pending ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { vm.pendingDeleteOriginal.value = null },
            title = { Text("Delete the original?") },
            text = {
                Text(
                    "\"${pending.name}\" is now encrypted in your vault. Delete the " +
                        "original copy from your device so it only exists here?"
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = { vm.deleteOriginal(context, pending.uri) }
                ) { Text("Delete original") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(
                    onClick = { vm.pendingDeleteOriginal.value = null }
                ) { Text("Keep it") }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CategoryRow(
    selected: VaultType?,
    onSelect: (VaultType?) -> Unit,
    onImportContacts: () -> Unit,
    onAddFile: () -> Unit,
) {
    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        androidx.compose.foundation.layout.Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(selected == null, { onSelect(null) }, label = { Text("All") })
            VaultType.entries.forEach { t ->
                FilterChip(selected == t, { onSelect(t) }, label = { Text(t.name.lowercase()) })
            }
        }
        if (selected == VaultType.CONTACT || selected == null) {
            Button(onClick = onImportContacts) { Text("Import contacts into vault") }
        }
        if (selected == VaultType.FILE || selected == null) {
            Button(onClick = onAddFile) { Text("Add photo or document") }
        }
    }
}
