package io.github.letdown2491.satori.ui.util

import android.content.ClipData
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.text.AnnotatedString
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Copies and pastes plain text. [LocalClipboard] only has suspend functions, so this runs them
 * in the screen's scope, keeping call sites as simple as the old ClipboardManager.
 */
class TextClipboard internal constructor(
    private val clipboard: Clipboard,
    private val scope: CoroutineScope
) {
    fun setText(text: AnnotatedString) = setText(text.text)

    fun setText(text: String) {
        scope.launch { clipboard.setClipEntry(ClipData.newPlainText("", text).toClipEntry()) }
    }

    /** Reads the clipboard's text, if it has any, and passes it to [onText]. */
    fun readText(onText: (String) -> Unit) {
        scope.launch {
            val clip = clipboard.getClipEntry()?.clipData ?: return@launch
            if (clip.itemCount == 0) return@launch
            clip.getItemAt(0).text?.toString()?.let(onText)
        }
    }
}

@Composable
fun rememberTextClipboard(): TextClipboard {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    return remember(clipboard, scope) { TextClipboard(clipboard, scope) }
}
