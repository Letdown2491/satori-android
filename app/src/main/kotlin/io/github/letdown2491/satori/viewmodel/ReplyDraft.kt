package io.github.letdown2491.satori.viewmodel

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** A reply being typed under a notification. Kept outside the list, whose rows come and go as it scrolls. */
class ReplyDraft {
    val text = TextFieldState()
    var sending by mutableStateOf(false)
        private set

    fun onSending() { sending = true }

    /** Without [sent] the text stays to try again, and so does anything typed meanwhile. */
    fun onDone(content: String, sent: Boolean) {
        sending = false
        if (sent) text.edit { replace(0, length, withoutSent(toString(), content)) }
    }

    companion object {
        internal fun withoutSent(text: String, sent: String): String {
            val typed = text.trimStart()
            return if (typed.startsWith(sent)) typed.removePrefix(sent).trimStart() else text
        }
    }
}
