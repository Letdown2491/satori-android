package io.github.letdown2491.satori.ui.util

import android.content.Context
import io.github.letdown2491.satori.R
import java.util.Locale

/** Centralized formatter for bitcoin amounts. */
object AmountFormatter {

    /** Short form used inline (feed zap counts, etc.), such as "1.2k" or "3.4M". */
    fun formatShort(sats: Long): String = formatSatsShort(sats)

    /** Full form used for balances and transactions, such as "1,234 sats". */
    fun formatFull(sats: Long, context: Context): String =
        context.getString(R.string.amount_sats_format, formatSatsOnly(sats))

    /** Raw sat rendering without the "sats" suffix (e.g. big balance number). */
    fun formatSatsOnly(sats: Long): String = String.format(Locale.getDefault(), "%,d", sats)

    /** Short sat formatter matching the prior inline helper ("1.2k", "3.4M"). */
    fun formatSatsShort(sats: Long): String = when {
        sats >= 1_000_000 -> String.format(Locale.getDefault(), "%.1fM", sats / 1_000_000.0)
        sats >= 1_000 -> String.format(Locale.getDefault(), "%.1fk", sats / 1_000.0)
        else -> sats.toString()
    }
}
