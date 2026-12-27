package com.dataguard.vault.security

import android.app.KeyguardManager
import android.os.Build
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/**
 * Asks for a strong biometric or the phone's screen lock. Create it in onCreate.
 *
 * Android 11+ offers both in one prompt. Older versions do not support that combination, so there the
 * fingerprint prompt has a button that leads to the system's PIN/pattern screen.
 */
class OwnerCheck(
    private val activity: FragmentActivity,
    private val onSuccess: () -> Unit,
    private val onFailure: (String?) -> Unit,
) {
    private val keyguard = activity.getSystemService(KeyguardManager::class.java)
    private val combined = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    private val screenLock =
        activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (it.resultCode == android.app.Activity.RESULT_OK) onSuccess() else onFailure(null)
        }

    private val prompt = BiometricPrompt(
        activity,
        ContextCompat.getMainExecutor(activity),
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()

            override fun onAuthenticationError(code: Int, message: CharSequence) = when (code) {
                BiometricPrompt.ERROR_USER_CANCELED, BiometricPrompt.ERROR_CANCELED -> onFailure(null)
                BiometricPrompt.ERROR_NEGATIVE_BUTTON -> askScreenLock()
                else -> if (combined) onFailure(message.toString()) else askScreenLock()
            }
        },
    )

    val hasScreenLock: Boolean get() = keyguard.isDeviceSecure

    fun ask() {
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Buka DataGuard")
            .setSubtitle("Pastikan ini Anda")
        when {
            combined -> prompt.authenticate(
                info.setAllowedAuthenticators(BIOMETRIC_STRONG or DEVICE_CREDENTIAL).build()
            )
            BiometricManager.from(activity).canAuthenticate(BIOMETRIC_STRONG) ==
                BiometricManager.BIOMETRIC_SUCCESS -> prompt.authenticate(
                info.setAllowedAuthenticators(BIOMETRIC_STRONG).setNegativeButtonText("Pakai PIN/pola").build()
            )
            else -> askScreenLock()
        }
    }

    fun askScreenLock() {
        @Suppress("DEPRECATION")
        val intent = keyguard.createConfirmDeviceCredentialIntent("Buka DataGuard", "Pastikan ini Anda")
        if (intent == null) onFailure("Kunci layar tidak tersedia") else screenLock.launch(intent)
    }
}
