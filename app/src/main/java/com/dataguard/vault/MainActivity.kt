package com.dataguard.vault

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.dataguard.vault.security.BiometricGate
import com.dataguard.vault.ui.VaultApp

/**
 * Single activity. It is a FragmentActivity because androidx BiometricPrompt needs
 * one. It locks the vault whenever the app leaves the foreground, and blocks
 * screenshots / the recents thumbnail with FLAG_SECURE.
 */
class MainActivity : FragmentActivity() {

    private var unlocked by mutableStateOf(false)
    private var gateMessage by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Keep vault screens out of screenshots and the app switcher preview.
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE,
        )

        // Re-lock the moment we go to the background; require unlock on return.
        lifecycle.addObserver(LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) unlocked = false
        })

        setContent {
            VaultApp(
                unlocked = unlocked,
                gateMessage = gateMessage,
                onUnlockRequested = ::requestUnlock,
            )
        }
    }

    override fun onResume() {
        super.onResume()
        if (!unlocked) requestUnlock()
    }

    private fun requestUnlock() {
        when (BiometricGate.availability(this)) {
            BiometricGate.Availability.Ready ->
                BiometricGate.prompt(
                    activity = this,
                    onSuccess = { unlocked = true; gateMessage = null },
                    onFailure = { reason -> gateMessage = reason },
                )
            BiometricGate.Availability.NoneEnrolled ->
                gateMessage = "Set a screen lock (PIN/pattern/fingerprint) in system " +
                    "settings first — the vault needs it to protect your data."
            BiometricGate.Availability.Unsupported ->
                gateMessage = "This device cannot provide a secure lock."
        }
    }
}
