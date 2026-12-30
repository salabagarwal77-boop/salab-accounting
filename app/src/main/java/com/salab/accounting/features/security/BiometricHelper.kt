package com.salab.accounting.features.security

import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat

/**
 * Native Android BiometricPrompt wrapper (API 28+ / Android 9+) with zero external Gradle dependencies.
 * Works directly on ComponentActivity without requiring FragmentActivity migration.
 * Stores toggle inside salab_security_prefs (excluded from Android Auto Backup).
 */
object BiometricPrefs {
    private const val SECURITY_PREF_NAME = "salab_security_prefs"
    private const val KEY_BIOMETRIC_ENABLED = "biometric_unlock_enabled"

    private fun secPrefs(context: Context) =
        context.getSharedPreferences(SECURITY_PREF_NAME, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean =
        secPrefs(context).getBoolean(KEY_BIOMETRIC_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        secPrefs(context).edit().putBoolean(KEY_BIOMETRIC_ENABLED, enabled).apply()
    }
}

object BiometricHelper {

    @Suppress("DEPRECATION")
    fun isDeviceBiometricAvailable(context: Context): Boolean {
        return try {
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> {
                    val bm = context.getSystemService(BiometricManager::class.java) ?: return false
                    bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) ==
                        BiometricManager.BIOMETRIC_SUCCESS
                }
                Build.VERSION.SDK_INT == Build.VERSION_CODES.Q -> {
                    val bm = context.getSystemService(BiometricManager::class.java) ?: return false
                    bm.canAuthenticate() == BiometricManager.BIOMETRIC_SUCCESS
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.P -> {
                    val fm = context.getSystemService(android.hardware.fingerprint.FingerprintManager::class.java)
                    fm != null && fm.isHardwareDetected && fm.hasEnrolledFingerprints()
                }
                else -> false
            }
        } catch (_: Exception) {
            false
        }
    }

    fun availabilityLabel(context: Context): String {
        return when {
            Build.VERSION.SDK_INT < Build.VERSION_CODES.P -> "Android 9+ zaroori hai (PIN fallback active)"
            isDeviceBiometricAvailable(context) -> "Fingerprint / Face unlock ready"
            else -> "Phone settings me fingerprint/face add karein"
        }
    }

    fun authenticate(
        context: Context,
        title: String = "Unlock Salab Accounting",
        subtitle: String = "Owner fingerprint ya face scan karein",
        negativeButtonText: String = "Use PIN",
        onSuccess: () -> Unit,
        onFallbackPin: () -> Unit,
        onError: (String) -> Unit
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            onError("Is Android version par PIN lock use karein.")
            onFallbackPin()
            return
        }
        try {
            val executor = ContextCompat.getMainExecutor(context)
            val signal = CancellationSignal()
            val prompt = BiometricPrompt.Builder(context)
                .setTitle(title)
                .setSubtitle(subtitle)
                .setNegativeButton(negativeButtonText, executor) { _, _ ->
                    onFallbackPin()
                }
                .build()

            prompt.authenticate(
                signal,
                executor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                        onSuccess()
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                        val msg = errString?.toString().orEmpty()
                        if (msg.isNotBlank()) onError(msg)
                        onFallbackPin()
                    }

                    override fun onAuthenticationFailed() {
                        // System prompt stays visible so user can retry
                    }
                }
            )
        } catch (e: Exception) {
            onError(e.message ?: "Biometric unavailable")
            onFallbackPin()
        }
    }
}
