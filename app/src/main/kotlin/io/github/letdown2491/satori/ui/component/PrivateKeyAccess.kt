package io.github.letdown2491.satori.ui.component

import android.app.KeyguardManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.widget.Toast
import androidx.biometric.BiometricManager.Authenticators
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import io.github.letdown2491.satori.R

private const val NSEC_CLIPBOARD_CLEAR_MS = 60_000L

private fun Context.findFragmentActivity(): FragmentActivity? {
    var ctx = this
    while (ctx is ContextWrapper) {
        if (ctx is FragmentActivity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

/**
 * Asks for the phone's screen lock before giving access to a private key. Access is only
 * given without asking if the phone has no screen lock.
 */
fun authenticateForPrivateKey(context: Context, onSuccess: () -> Unit) {
    val activity = context.findFragmentActivity() ?: return
    if (!context.getSystemService(KeyguardManager::class.java).isDeviceSecure) {
        onSuccess()
        return
    }

    val callback = object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()

        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
            if (errorCode != BiometricPrompt.ERROR_USER_CANCELED &&
                errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON
            ) {
                Toast.makeText(
                    context, context.getString(R.string.settings_auth_failed, errString), Toast.LENGTH_SHORT
                ).show()
            }
        }
    }
    // Before Android 11, asking for only the PIN, pattern or password isn't supported
    val allowed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Authenticators.DEVICE_CREDENTIAL
    } else {
        Authenticators.BIOMETRIC_WEAK or Authenticators.DEVICE_CREDENTIAL
    }
    val prompt = BiometricPrompt.PromptInfo.Builder()
        .setTitle(context.getString(R.string.btn_reveal_private_key))
        .setDescription(context.getString(R.string.settings_authenticate_view_key))
        .setAllowedAuthenticators(allowed)
        .build()
    BiometricPrompt(activity, ContextCompat.getMainExecutor(context), callback).authenticate(prompt)
}

/** Copies a private key, hides it from clipboard previews and clears it after a minute. */
fun copyPrivateKey(context: Context, nsec: String) {
    val clip = ClipData.newPlainText("", nsec)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        clip.description.extras = PersistableBundle().apply {
            putBoolean("android.content.extra.IS_SENSITIVE", true)
        }
    }
    val clipboard = context.getSystemService(ClipboardManager::class.java)
    clipboard.setPrimaryClip(clip)
    Toast.makeText(
        context, context.getString(R.string.settings_private_key_copied_autoclear), Toast.LENGTH_SHORT
    ).show()
    // Only clears the clipboard if it still holds this key. On Android 10+ clipboard access
    // needs focus, so this is skipped if the app is in the background by then.
    Handler(Looper.getMainLooper()).postDelayed({
        val current = try {
            clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
        } catch (_: SecurityException) {
            null
        }
        if (current == nsec) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                clipboard.clearPrimaryClip()
            } else {
                clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
            }
        }
    }, NSEC_CLIPBOARD_CLEAR_MS)
}
