package com.dataguard.vault.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.dataguard.vault.data.VaultItem
import com.dataguard.vault.data.VaultType

/** A single row in the vault list. */
@Composable
fun VaultRow(item: VaultItem, onClick: () -> Unit, onDelete: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.padding(end = 8.dp)) {
                Text(item.title, style = MaterialTheme.typography.titleMedium)
                val subtitle = when (item.type) {
                    VaultType.PASSWORD -> item.username
                    VaultType.CONTACT -> item.username
                    VaultType.NOTE -> item.body.take(40)
                    VaultType.FILE -> listOf(item.secret, item.username)
                        .filter { it.isNotBlank() }.joinToString(" · ")
                }
                if (subtitle.isNotBlank()) {
                    Text(subtitle, style = MaterialTheme.typography.bodySmall)
                }
                Text(item.type.name.lowercase(), style = MaterialTheme.typography.labelSmall)
            }
            Row {
                TextButton(onClick = onClick) { Text("Open") }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Filled.Delete, contentDescription = "Delete")
                }
            }
        }
    }
}

/** What the editor dialog is working on. */
data class EditTarget(
    val id: String? = null,
    val type: VaultType,
    val title: String = "",
    val username: String = "",
    val secret: String = "",
    val body: String = "",
) {
    companion object {
        fun from(i: VaultItem) = EditTarget(i.id, i.type, i.title, i.username, i.secret, i.body)
    }

    fun toItem(): VaultItem = VaultItem(
        id = id ?: java.util.UUID.randomUUID().toString(),
        type = type, title = title, username = username, secret = secret, body = body,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ItemEditorDialog(
    target: EditTarget,
    onDismiss: () -> Unit,
    onSave: (VaultItem) -> Unit,
) {
    var title by remember { mutableStateOf(target.title) }
    var username by remember { mutableStateOf(target.username) }
    var secret by remember { mutableStateOf(target.secret) }
    var body by remember { mutableStateOf(target.body) }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                onSave(
                    target.copy(
                        title = title, username = username, secret = secret, body = body
                    ).toItem()
                )
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        title = { Text("${target.type.name.lowercase()} entry") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val titleLabel = when (target.type) {
                    VaultType.PASSWORD -> "Service"
                    VaultType.CONTACT -> "Name"
                    else -> "Title"
                }
                OutlinedTextField(title, { title = it }, label = { Text(titleLabel) })

                when (target.type) {
                    VaultType.PASSWORD -> {
                        OutlinedTextField(username, { username = it }, label = { Text("Username") })
                        OutlinedTextField(
                            secret, { secret = it }, label = { Text("Password") },
                            visualTransformation = PasswordVisualTransformation(),
                        )
                    }
                    VaultType.CONTACT -> {
                        OutlinedTextField(username, { username = it }, label = { Text("Phone") })
                        OutlinedTextField(body, { body = it }, label = { Text("Notes / email") })
                    }
                    VaultType.NOTE -> {
                        OutlinedTextField(body, { body = it }, label = { Text("Note") })
                    }
                    VaultType.FILE -> {
                        Text("File import comes next; this entry stores a reference.")
                    }
                }
            }
        },
    )
}
