package io.github.letdown2491.satori.ui.component

import android.app.Activity
import android.app.KeyguardManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.view.Window
import android.view.WindowManager
import android.widget.Toast
import androidx.biometric.BiometricManager.Authenticators
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import io.github.letdown2491.satori.R
import java.util.WeakHashMap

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
fun authenticateForPrivateKey(
    context: Context,
    title: Int = R.string.btn_reveal_private_key,
    description: Int? = R.string.settings_authenticate_view_key,
    onSuccess: () -> Unit
) {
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
        .setTitle(context.getString(title))
        .setDescription(description?.let(context::getString))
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

/** How many screens currently need [WindowManager.LayoutParams.FLAG_SECURE], per window. */
private val secureUsers = WeakHashMap<Window, Int>()

/**
 * Keeps the window out of screenshots, screen recordings and the recent apps view while
 * [active] is true. Other screens can use this at the same time: the flag is only cleared when
 * none of them need it.
 */
@Composable
fun SecureWindowWhile(active: Boolean) {
    val context = LocalContext.current
    DisposableEffect(active) {
        val window = if (active) context.findWindow() else null
        if (window != null) {
            val count = secureUsers[window] ?: 0
            if (count == 0) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            secureUsers[window] = count + 1
        }
        onDispose {
            if (window != null) {
                val count = (secureUsers[window] ?: 1) - 1
                if (count <= 0) {
                    secureUsers.remove(window)
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    secureUsers[window] = count
                }
            }
        }
    }
}

private fun Context.findWindow(): Window? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current.window
        current = current.baseContext
    }
    return null
}
