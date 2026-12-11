package io.github.letdown2491.satori.ui.util

import android.content.Context
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

/**
 * Text a view model gives a screen to show (#67). View models have no Context, so they can't
 * look up translated strings themselves: they pass a string resource and its arguments, and the
 * screen turns it into text. Text that comes from elsewhere, such as a relay's or a wallet's own
 * error message, passes through as it is. An argument can itself be a UiText, and is resolved
 * the same way.
 */
sealed interface UiText {
    data class Res(@StringRes val id: Int, val args: List<Any> = emptyList()) : UiText
    data class Plural(@PluralsRes val id: Int, val count: Int, val args: List<Any> = emptyList()) : UiText
    data class Raw(val text: String) : UiText
}

fun uiText(@StringRes id: Int, vararg args: Any): UiText = UiText.Res(id, args.toList())

fun uiPlural(@PluralsRes id: Int, count: Int, vararg args: Any): UiText = UiText.Plural(id, count, args.toList())

/** [text] when there is some, such as an exception's message, otherwise the string [fallback]. */
fun uiTextOr(text: String?, @StringRes fallback: Int): UiText =
    if (text.isNullOrBlank()) UiText.Res(fallback) else UiText.Raw(text)

@Composable
fun UiText.asString(): String = asString(LocalContext.current)

fun UiText.asString(context: Context): String = when (this) {
    is UiText.Res -> context.getString(id, *resolved(args, context))
    is UiText.Plural -> context.resources.getQuantityString(id, count, *resolved(args, context))
    is UiText.Raw -> text
}

private fun resolved(args: List<Any>, context: Context): Array<Any> =
    args.map { if (it is UiText) it.asString(context) else it }.toTypedArray()
