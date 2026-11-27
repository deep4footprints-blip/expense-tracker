package com.deep.expense.security

import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.deep.expense.Store
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** K3: biometric / device-credential lock with a timeout after the app goes to the background. */
object AppLock : DefaultLifecycleObserver {
    private var backgroundAt = 0L
    private val _locked = MutableStateFlow(true)
    val locked: StateFlow<Boolean> = _locked

    fun install() { ProcessLifecycleOwner.get().lifecycle.addObserver(this); _locked.value = Store.prefs.lockEnabled }

    override fun onStop(owner: LifecycleOwner) { backgroundAt = System.currentTimeMillis() }
    override fun onStart(owner: LifecycleOwner) {
        if (!Store.prefs.lockEnabled) { _locked.value = false; return }
        if (backgroundAt > 0 && System.currentTimeMillis() - backgroundAt > Store.prefs.lockTimeoutMin * 60_000L) _locked.value = true
    }

    private const val AUTH = BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL

    fun canAuthenticate(a: FragmentActivity) = BiometricManager.from(a).canAuthenticate(AUTH) == BiometricManager.BIOMETRIC_SUCCESS

    fun prompt(a: FragmentActivity, onResult: (Boolean, String?) -> Unit) {
        if (!canAuthenticate(a)) { _locked.value = false; onResult(true, "No screen lock set up on this phone"); return }
        val p = BiometricPrompt(a, ContextCompat.getMainExecutor(a), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { _locked.value = false; onResult(true, null) }
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) { onResult(false, errString.toString()) }
        })
        p.authenticate(BiometricPrompt.PromptInfo.Builder().setTitle("Unlock Expense Tracker").setAllowedAuthenticators(AUTH).build())
    }

    fun unlockedByUser() { _locked.value = false }
}
