package com.example.security

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Manages inactivity / manual screen lock with Biometric (Strong/Weak), Device Credential,
 * KeyguardManager fallback, and Google re-verification when no device lock is configured.
 */
object AppLockManager {
    private const val TAG = "AppLockManager"
    const val PREFS_LOCK = "masaken_app_lock"
    private const val PREF_BACKGROUNDED_AT = "backgrounded_at_elapsed_ms"
    private const val PREF_IS_LOCKED = "is_locked_persisted"
    private const val INACTIVITY_TIMEOUT_MS = 120_000L // 2 minutes

    private val _isLocked = MutableStateFlow(false)
    val isLocked: StateFlow<Boolean> = _isLocked.asStateFlow()

    private val _lastLockMessage = MutableStateFlow<String?>(null)
    val lastLockMessage: StateFlow<String?> = _lastLockMessage.asStateFlow()

    @Volatile
    private var backgroundedAtElapsed: Long = 0L

    @Volatile
    private var cachedPrefs: android.content.SharedPreferences? = null

    @Volatile
    private var cachedBestAuthenticators: Int? = null

    @Volatile
    private var cachedAuthResolved: Boolean = false

    fun prewarm(context: Context): android.content.SharedPreferences {
        return cachedPrefs ?: context.applicationContext
            .getSharedPreferences(PREFS_LOCK, Context.MODE_PRIVATE)
            .also { p ->
                cachedPrefs = p
                val stored = p.getLong(PREF_BACKGROUNDED_AT, 0L)
                if (stored > backgroundedAtElapsed) {
                    backgroundedAtElapsed = stored
                }
                if (p.getBoolean(PREF_IS_LOCKED, false)) {
                    _isLocked.value = true
                    if (_lastLockMessage.value.isNullOrBlank()) {
                        _lastLockMessage.value = "Session locked. Verify identity to continue."
                    }
                }
            }
    }

    private fun prefs(context: Context): android.content.SharedPreferences =
        cachedPrefs ?: prewarm(context)

    fun onAppBackgrounded(context: Context) {
        val now = SystemClock.elapsedRealtime()
        backgroundedAtElapsed = now
        prefs(context)
            .edit()
            .putLong(PREF_BACKGROUNDED_AT, now)
            .apply()
    }

    fun onAppForegrounded(context: Context, isSignedIn: Boolean) {
        if (!isSignedIn) {
            resetOnSignOut(context)
            return
        }
        val p = prefs(context)
        if (p.getBoolean(PREF_IS_LOCKED, false)) {
            if (!_isLocked.value) {
                _isLocked.value = true
                if (_lastLockMessage.value.isNullOrBlank()) {
                    _lastLockMessage.value = "Session locked. Verify identity to continue."
                }
            }
            return
        }
        if (_isLocked.value) return
        val stored = p.getLong(PREF_BACKGROUNDED_AT, 0L)
        val lastBg = maxOf(backgroundedAtElapsed, stored)
        if (lastBg > 0L) {
            val now = SystemClock.elapsedRealtime()
            val elapsed = now - lastBg
            if (elapsed >= INACTIVITY_TIMEOUT_MS || now < lastBg) {
                _isLocked.value = true
                _lastLockMessage.value = "Session locked after inactivity."
                p.edit().putBoolean(PREF_IS_LOCKED, true).apply()
            }
        }
    }

    fun lockNow(context: Context? = null) {
        _lastLockMessage.value = "Locked manually by operator."
        _isLocked.value = true
        val p = if (context != null) prefs(context) else cachedPrefs
        p?.edit()?.putBoolean(PREF_IS_LOCKED, true)?.commit()
    }

    fun markUnlocked(context: Context) {
        backgroundedAtElapsed = 0L
        _lastLockMessage.value = null
        _isLocked.value = false
        prefs(context)
            .edit()
            .remove(PREF_BACKGROUNDED_AT)
            .remove(PREF_IS_LOCKED)
            .apply()
    }

    fun resetOnSignOut(context: Context? = null) {
        backgroundedAtElapsed = 0L
        _lastLockMessage.value = null
        _isLocked.value = false
        if (context != null) {
            prefs(context)
                .edit()
                .remove(PREF_BACKGROUNDED_AT)
                .remove(PREF_IS_LOCKED)
                .apply()
        }
    }

    internal fun clearInMemoryStateForTest() {
        cachedPrefs = null
        backgroundedAtElapsed = 0L
        _isLocked.value = false
        _lastLockMessage.value = null
    }

    fun supportedAuthenticators(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        } else {
            BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        }

    fun resolveBestAuthenticators(context: Context): Int? {
        val manager = BiometricManager.from(context)
        val candidates = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            listOf(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL,
                BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL,
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
        } else {
            listOf(
                BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
        }
        val resolved = candidates.firstOrNull { flags ->
            runCatching { manager.canAuthenticate(flags) == BiometricManager.BIOMETRIC_SUCCESS }
                .getOrDefault(false)
        }
        cachedBestAuthenticators = resolved
        cachedAuthResolved = true
        return resolved
    }

    fun isDeviceCredentialSecure(context: Context): Boolean {
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        return km?.isDeviceSecure == true
    }

    fun canUseBiometricOrDeviceCredential(context: Context): Boolean =
        resolveBestAuthenticators(context) != null || isDeviceCredentialSecure(context)

    @Suppress("DEPRECATION")
    fun createConfirmDeviceCredentialIntent(context: Context): Intent? {
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager ?: return null
        if (!km.isDeviceSecure) return null
        return km.createConfirmDeviceCredentialIntent(
            "Unlock Masaken Mesaimeer",
            "Verify your device PIN, pattern, or password to access operational logs."
        )
    }

    fun setLockMessage(message: String?) {
        _lastLockMessage.value = message
    }

    fun promptUnlock(
        activity: FragmentActivity,
        onLaunchDeviceCredentialIntent: ((Intent) -> Unit)? = null,
        onFailureMessage: (String) -> Unit = {}
    ) {
        val bestAuth = if (cachedAuthResolved) cachedBestAuthenticators else resolveBestAuthenticators(activity)
        if (bestAuth == null) {
            val fallbackIntent = createConfirmDeviceCredentialIntent(activity)
            if (fallbackIntent != null && onLaunchDeviceCredentialIntent != null) {
                _lastLockMessage.value = null
                onLaunchDeviceCredentialIntent(fallbackIntent)
                return
            }
            val msg = "No biometric or device PIN is set up on this device. Tap Verify with Google below or set a screen lock in Settings."
            _lastLockMessage.value = msg
            onFailureMessage(msg)
            return
        }

        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    markUnlocked(activity)
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    when (errorCode) {
                        BiometricPrompt.ERROR_NO_DEVICE_CREDENTIAL,
                        BiometricPrompt.ERROR_NO_BIOMETRICS,
                        BiometricPrompt.ERROR_HW_NOT_PRESENT,
                        BiometricPrompt.ERROR_HW_UNAVAILABLE -> {
                            val fallbackIntent = createConfirmDeviceCredentialIntent(activity)
                            if (fallbackIntent != null && onLaunchDeviceCredentialIntent != null) {
                                _lastLockMessage.value = null
                                onLaunchDeviceCredentialIntent(fallbackIntent)
                            } else {
                                val msg = "Biometric/PIN unavailable ($errString). Verify with Google or check device lock settings."
                                _lastLockMessage.value = msg
                                onFailureMessage(msg)
                            }
                        }
                        BiometricPrompt.ERROR_USER_CANCELED,
                        BiometricPrompt.ERROR_NEGATIVE_BUTTON,
                        BiometricPrompt.ERROR_CANCELED -> {
                            _lastLockMessage.value = "Unlock canceled. Tap Unlock to try again."
                        }
                        else -> {
                            val msg = errString.toString()
                            _lastLockMessage.value = msg
                            onFailureMessage(msg)
                        }
                    }
                }
            }
        )

        val promptInfoBuilder = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock Masaken Mesaimeer")
            .setSubtitle("Verify biometric or device PIN to access operational records")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            promptInfoBuilder.setAllowedAuthenticators(bestAuth)
        } else {
            @Suppress("DEPRECATION")
            promptInfoBuilder.setDeviceCredentialAllowed(true)
        }

        try {
            _lastLockMessage.value = null
            prompt.authenticate(promptInfoBuilder.build())
        } catch (e: Exception) {
            Log.w(TAG, "BiometricPrompt.authenticate failed, attempting fallback", e)
            val fallbackIntent = createConfirmDeviceCredentialIntent(activity)
            if (fallbackIntent != null && onLaunchDeviceCredentialIntent != null) {
                onLaunchDeviceCredentialIntent(fallbackIntent)
            } else {
                val msg = e.localizedMessage ?: "Unable to open biometric prompt. Try Verify with Google."
                _lastLockMessage.value = msg
                onFailureMessage(msg)
            }
        }
    }
}
