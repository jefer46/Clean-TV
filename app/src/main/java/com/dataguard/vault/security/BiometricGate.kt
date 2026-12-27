package com.dataguard.vault.security

import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/**
 * The lock screen of the whole app. Before any vault data is shown, the user must
 * pass a biometric prompt (fingerprint/face) OR the device PIN/pattern/password as
 * a fallback, so the app still works on phones without a fingerprint sensor.
 */
object BiometricGate {

    private const val ALLOWED = BIOMETRIC_STRONG or DEVICE_CREDENTIAL

    sealed interface Availability {
        data object Ready : Availability
        /** Device has no PIN/biometric set up at all; vault should refuse to run. */
        data object NoneEnrolled : Availability
        data object Unsupported : Availability
    }

    fun availability(activity: FragmentActivity): Availability {
        return when (BiometricManager.from(activity).canAuthenticate(ALLOWED)) {
            BiometricManager.BIOMETRIC_SUCCESS -> Availability.Ready
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> Availability.NoneEnrolled
            else -> Availability.Unsupported
        }
    }

    fun prompt(
        activity: FragmentActivity,
        onSuccess: () -> Unit,
        onFailure: (reason: String) -> Unit,
    ) {
        val executor = ContextCompat.getMainExecutor(activity)
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) =
                onSuccess()

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) =
                onFailure(errString.toString())
            // onAuthenticationFailed (a single bad fingerprint) is intentionally ignored;
            // the system prompt lets the user retry.
        }

        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock DataGuard")
            .setSubtitle("Your vault is locked")
            .setAllowedAuthenticators(ALLOWED)
            .build()

        BiometricPrompt(activity, executor, callback).authenticate(info)
    }
}
