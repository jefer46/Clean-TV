package com.dataguard.vault

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.fragment.app.FragmentActivity
import com.dataguard.vault.data.SharedDocuments
import com.dataguard.vault.security.OwnerCheck
import com.dataguard.vault.ui.Phase
import com.dataguard.vault.ui.Picked
import com.dataguard.vault.ui.Pickers
import com.dataguard.vault.ui.VaultApp
import com.dataguard.vault.ui.VaultViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Locks the vault whenever the app leaves the screen and keeps it out of screenshots. */
class MainActivity : FragmentActivity() {
    private val vm: VaultViewModel by viewModels()
    private lateinit var owner: OwnerCheck
    private var askOnResume = false

    // Registered here, not in Compose: the vault UI is gone while a picker is open because the app locks.
    private val pickFiles = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) {
        if (it.isNotEmpty()) vm.picked = Picked.Files(it)
    }
    private val pickBackupTarget =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) {
            if (it != null) vm.picked = Picked.BackupTarget(it)
        }
    private val pickBackupSource = registerForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) vm.picked = Picked.BackupSource(it)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)

        owner = OwnerCheck(
            this,
            onSuccess = { askOnResume = false; vm.unlock(onNotAuthenticated = owner::askScreenLock) },
            onFailure = { reason -> askOnResume = false; vm.gateMessage = reason },
        )
        val any = arrayOf("*/*")
        val pickers = Pickers(
            files = { pickFiles.launch(any) },
            backupTarget = {
                val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                pickBackupTarget.launch("DataGuard-backup-$day.dgbackup")
            },
            backupSource = { pickBackupSource.launch(any) },
        )
        setContent { VaultApp(vm, pickers, onUnlock = ::requestUnlock) }
    }

    override fun onStart() {
        super.onStart()
        SharedDocuments.clear(this) // back from a document viewer, or a fresh start
        askOnResume = true
    }

    override fun onResume() {
        super.onResume()
        if (askOnResume && vm.phase == Phase.LOCKED) {
            askOnResume = false
            requestUnlock()
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) vm.lock()
    }

    private fun requestUnlock() {
        if (owner.hasScreenLock) owner.ask()
        else vm.gateMessage = "Pasang dulu kunci layar (PIN, pola, atau sidik jari) di Setelan HP. " +
            "Brankas membutuhkannya untuk melindungi data Anda."
    }
}
