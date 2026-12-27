package com.dataguard.vault.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.text.format.DateFormat
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dataguard.vault.data.ScannedApp
import com.dataguard.vault.data.SharedDocuments
import com.dataguard.vault.data.VaultItem
import com.dataguard.vault.data.VaultStore
import com.dataguard.vault.data.VaultType

val VaultType.label: String
    get() = when (this) {
        VaultType.NOTE -> "Catatan"
        VaultType.PASSWORD -> "Password"
        VaultType.CONTACT -> "Kontak"
        VaultType.FILE -> "File"
    }

private enum class Screen { HOME, TRASH, SCANNER }

@Composable
fun VaultScreens(vm: VaultViewModel, pickers: Pickers) {
    val context = LocalContext.current
    var screen by remember { mutableStateOf(Screen.HOME) }
    BackHandler(screen != Screen.HOME) { screen = Screen.HOME }

    when (screen) {
        Screen.HOME -> Home(vm, pickers, { screen = Screen.TRASH }, { screen = Screen.SCANNER })
        Screen.TRASH -> Trash(vm) { screen = Screen.HOME }
        Screen.SCANNER -> Scanner(vm) { screen = Screen.HOME }
    }

    when (val picked = vm.picked) {
        is Picked.Files -> LaunchedEffect(picked) { vm.picked = null; vm.importFiles(picked.uris) }
        is Picked.BackupTarget -> PasswordDialog(
            creating = true,
            onDismiss = { vm.picked = null; vm.discardBackup(picked.uri) },
            onDone = { vm.picked = null; vm.backup(picked.uri, it) },
        )
        is Picked.BackupSource -> PasswordDialog(
            creating = false,
            onDismiss = { vm.picked = null },
            onDone = { vm.picked = null; vm.restore(picked.uri, it) },
        )
        null -> Unit
    }

    val document = vm.documentToOpen
    LaunchedEffect(document) {
        if (document != null) {
            vm.documentToOpen = null
            if (!SharedDocuments.view(context, document.first, document.second)) {
                Toast.makeText(context, "Tidak ada aplikasi untuk membuka file ini", Toast.LENGTH_LONG).show()
            }
        }
    }

    if (vm.originals.isNotEmpty()) {
        val list = vm.originals
        ConfirmDialog(
            title = "Hapus file asli?",
            text = "Salinan terenkripsi sudah ada di brankas: ${list.joinToString { it.name }}.\n\n" +
                "Kalau file asli dihapus, satu-satunya salinan ada di brankas. File ini belum masuk " +
                "backup, jadi sebaiknya buat backup dulu.",
            action = "Hapus asli",
            dismiss = "Simpan asli",
            onConfirm = { vm.deleteOriginals(list) },
            onDismiss = { vm.originals = emptyList() },
        )
    }

    vm.editing?.let { item ->
        ItemEditor(
            item = item,
            isNew = vm.items.none { it.id == item.id },
            onChange = { vm.editing = it },
            onDismiss = { vm.editing = null },
            onSave = { vm.editing = null; vm.save(it) },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Home(vm: VaultViewModel, pickers: Pickers, onTrash: () -> Unit, onScanner: () -> Unit) {
    val context = LocalContext.current
    var filter by remember { mutableStateOf<VaultType?>(null) }
    var query by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var viewing by remember { mutableStateOf<VaultItem?>(null) }
    val contacts = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) vm.importContacts() else vm.message = "Izin kontak tidak diberikan"
    }

    val live = vm.items.filterNot { it.inTrash }
    val shown = live.filter { (filter == null || it.type == filter) && it.matches(query) }
        .sortedBy { it.title.lowercase() }

    fun act(action: () -> Unit): () -> Unit = { menu = false; adding = false; action() }

    Scaffold(
        topBar = {
            TopAppBar(title = { Text("Brankas") }, actions = {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Menu") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("Buat backup") }, act(pickers.backupTarget))
                    DropdownMenuItem({ Text("Pulihkan backup") }, act(pickers.backupSource))
                    DropdownMenuItem({ Text("Periksa izin aplikasi") }, act(onScanner))
                    DropdownMenuItem({ Text("Sampah (${vm.items.count { it.inTrash }})") }, act(onTrash))
                }
            })
        },
        floatingActionButton = {
            Box {
                FloatingActionButton(onClick = { adding = true }) { Icon(Icons.Filled.Add, "Tambah") }
                DropdownMenu(adding, { adding = false }) {
                    listOf(VaultType.NOTE, VaultType.PASSWORD, VaultType.CONTACT).forEach { type ->
                        DropdownMenuItem({ Text(type.label) }, act { vm.editing = VaultItem(type = type, title = "") })
                    }
                    DropdownMenuItem({ Text("Foto atau dokumen") }, act(pickers.files))
                    DropdownMenuItem({ Text("Impor kontak HP") }, act {
                        contacts.launch(Manifest.permission.READ_CONTACTS)
                    })
                }
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            Busy(vm)
            if (live.isNotEmpty() && vm.changedSinceBackup) BackupNotice(vm.lastBackup, pickers.backupTarget)
            OutlinedTextField(
                query, { query = it },
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                placeholder = { Text("Cari") },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                singleLine = true,
            )
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(filter == null, { filter = null }, { Text("Semua") })
                VaultType.entries.forEach { FilterChip(filter == it, { filter = it }, { Text(it.label) }) }
            }
            if (shown.isEmpty()) {
                Text(
                    if (live.isEmpty()) "Brankas masih kosong. Tekan + untuk menambah."
                    else "Tidak ada yang cocok.",
                    Modifier.padding(24.dp),
                )
            }
            LazyColumn(
                contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 96.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(shown, key = { it.id }) { item ->
                    ItemCard(item, subtitle(item), onClick = { viewing = item }) {
                        IconButton({ vm.setTrashed(item, true) }) { Icon(Icons.Filled.Delete, "Pindahkan ke sampah") }
                    }
                }
            }
        }
    }

    viewing?.let { item ->
        if (item.type == VaultType.FILE) FileViewer(vm, item) { viewing = null }
        else ItemViewer(item, onEdit = { viewing = null; vm.editing = item }, onDismiss = { viewing = null }) {
            com.dataguard.vault.data.SecretClipboard.copy(context, it)
        }
    }
}

@Composable
private fun Busy(vm: VaultViewModel) {
    vm.busy?.let {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(it, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
    }
}

@Composable
private fun BackupNotice(last: Long, onBackup: () -> Unit) {
    val context = LocalContext.current
    Card(
        Modifier.fillMaxWidth().padding(16.dp, 0.dp, 16.dp, 8.dp),
        colors = CardDefaults.cardColors(MaterialTheme.colorScheme.primaryContainer),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (last == 0L) "Belum ada backup. Kalau HP hilang, isi brankas ikut hilang."
                else "Ada perubahan sejak backup ${DateFormat.getDateFormat(context).format(last)}.",
                Modifier.weight(1f).padding(vertical = 12.dp),
                style = MaterialTheme.typography.bodyMedium,
            )
            TextButton(onBackup) { Text("Backup") }
        }
    }
}

private fun subtitle(item: VaultItem): String = when (item.type) {
    VaultType.NOTE -> item.body.lineSequence().firstOrNull().orEmpty()
    VaultType.PASSWORD, VaultType.CONTACT, VaultType.FILE -> item.username
}.let { if (it.isBlank()) item.type.label else "${item.type.label} · $it" }

@Composable
private fun ItemCard(
    item: VaultItem, subtitle: String, onClick: (() -> Unit)? = null, actions: @Composable () -> Unit,
) {
    Card(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)) {
        Row(Modifier.padding(16.dp, 8.dp, 4.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    item.title.ifBlank { "(tanpa judul)" }, style = MaterialTheme.typography.titleMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(subtitle, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            actions()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SubScreen(title: String, onBack: () -> Unit, content: @Composable () -> Unit) = Scaffold(
    topBar = {
        TopAppBar(title = { Text(title) }, navigationIcon = {
            IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Kembali") }
        })
    },
) { pad -> Column(Modifier.padding(pad).fillMaxSize()) { content() } }

@Composable
private fun Trash(vm: VaultViewModel, onBack: () -> Unit) = SubScreen("Sampah", onBack) {
    var deleting by remember { mutableStateOf<Set<String>?>(null) }
    val trashed = vm.items.filter { it.inTrash }.sortedByDescending { it.deletedAt }
    Busy(vm)
    Text(
        if (trashed.isEmpty()) "Sampah kosong."
        else "Item dihapus permanen setelah ${VaultStore.TRASH_DAYS} hari.",
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
    if (trashed.isNotEmpty()) {
        TextButton({ deleting = trashed.map { it.id }.toSet() }, Modifier.padding(horizontal = 4.dp)) {
            Text("Kosongkan sampah")
        }
    }
    LazyColumn(contentPadding = PaddingValues(16.dp, 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(trashed, key = { it.id }) { item ->
            ItemCard(item, "${item.type.label} · sisa ${VaultStore.trashDaysLeft(item)} hari") {
                TextButton({ vm.setTrashed(item, false) }) { Text("Pulihkan") }
                IconButton({ deleting = setOf(item.id) }) { Icon(Icons.Filled.Delete, "Hapus permanen") }
            }
        }
    }
    deleting?.let { ids ->
        ConfirmDialog(
            title = "Hapus permanen?",
            text = "${ids.size} item akan dihapus dan tidak bisa dikembalikan.",
            action = "Hapus",
            onConfirm = { vm.deleteForever(ids) },
            onDismiss = { deleting = null },
        )
    }
}

@Composable
private fun Scanner(vm: VaultViewModel, onBack: () -> Unit) = SubScreen("Izin aplikasi", onBack) {
    val context = LocalContext.current
    var system by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { vm.scanApps() }
    Text(
        "Aplikasi di bawah ini punya akses ke data Anda. Punya izin belum tentu berbahaya. " +
            "Ketuk aplikasi untuk mencabut izin yang tidak perlu.",
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
    FilterChip(system, { system = !system }, { Text("Tampilkan aplikasi sistem") }, Modifier.padding(horizontal = 16.dp))
    val all = vm.apps
    if (all == null) {
        CircularProgressIndicator(Modifier.padding(24.dp))
        return@SubScreen
    }
    val shown = all.filter { system || !it.isSystem }
    if (shown.isEmpty()) Text("Tidak ada aplikasi dengan izin sensitif.", Modifier.padding(16.dp))
    LazyColumn(contentPadding = PaddingValues(16.dp, 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(shown, key = { it.packageName }) { app ->
            AppCard(app) {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", app.packageName, null))
                )
            }
        }
    }
}

@Composable
private fun AppCard(app: ScannedApp, onClick: () -> Unit) = Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
    Column(Modifier.padding(16.dp, 12.dp)) {
        Text(app.name, style = MaterialTheme.typography.titleMedium)
        val (special, normal) = app.access.partition { it.special }
        special.forEach {
            Text(it.label, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }
        if (normal.isNotEmpty()) Text(normal.joinToString { it.label }, style = MaterialTheme.typography.bodyMedium)
        if (!app.hasIcon && !app.isSystem) {
            Text(
                "Tidak punya ikon di layar utama. Periksa apakah Anda mengenalnya.",
                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
