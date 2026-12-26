package io.github.letdown2491.satori.ui.util

import io.github.letdown2491.satori.R
import io.github.letdown2491.satori.repo.ScrupleException
import io.github.letdown2491.satori.repo.ScrupleProblem
import java.math.BigDecimal
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

/** What went wrong with the Scruple wallet, and what to do about it. */
fun ScrupleProblem.text(): UiText = uiText(
    when (this) {
        ScrupleProblem.TOR -> R.string.scruple_err_tor
        ScrupleProblem.UNREACHABLE -> R.string.scruple_err_unreachable
        ScrupleProblem.BALANCE -> R.string.scruple_err_balance
        ScrupleProblem.FULL -> R.string.scruple_err_full
        ScrupleProblem.NO_COMMON_MINT -> R.string.scruple_err_no_common_mint
        ScrupleProblem.UNKNOWN_MINT -> R.string.scruple_err_unknown_mint
        ScrupleProblem.BAD_TOKEN -> R.string.scruple_err_bad_token
        ScrupleProblem.SEVERAL_NOTES -> R.string.scruple_err_several_notes
        ScrupleProblem.NOT_YOURS -> R.string.scruple_err_not_yours
        ScrupleProblem.SPENT -> R.string.scruple_err_spent
        ScrupleProblem.TOO_SMALL -> R.string.scruple_err_too_small
        ScrupleProblem.TOO_LARGE -> R.string.scruple_err_too_large
        ScrupleProblem.BAD_ADDRESS -> R.string.scruple_err_bad_address
        ScrupleProblem.BAD_WORDS -> R.string.scruple_err_bad_words
        ScrupleProblem.NO_WALLET -> R.string.scruple_err_no_wallet
        ScrupleProblem.STORAGE -> R.string.scruple_err_storage
        ScrupleProblem.UNFINISHED -> R.string.scruple_err_unfinished
        ScrupleProblem.UNDELIVERED -> R.string.scruple_err_undelivered
        ScrupleProblem.NOT_SIGNED -> R.string.scruple_err_not_signed
        ScrupleProblem.PIECES -> R.string.scruple_err_pieces
        ScrupleProblem.NO_ANSWER -> R.string.scruple_err_no_answer
        ScrupleProblem.OTHER -> R.string.scruple_err_other
    }
)

fun scrupleProblem(e: Exception): UiText = ((e as? ScrupleException)?.problem ?: ScrupleProblem.OTHER).text()

/** A title for [error]. "Zap failed" would invite a second payment while the first is still set aside. */
fun zapErrorTitle(error: UiText?): Int = when (error) {
    ScrupleProblem.UNFINISHED.text(), ScrupleProblem.UNDELIVERED.text(), ScrupleProblem.NOT_SIGNED.text() -> R.string.zap_not_finished
    else -> R.string.zap_failed
}

/** Grains as XSL, such as "0.0125". */
fun xsl(grains: Long, locale: Locale = Locale.getDefault()): String =
    DecimalFormat("#,##0.########", DecimalFormatSymbols.getInstance(locale)).format(BigDecimal.valueOf(grains, 8))

/** Short enough for a button: "1,000", "10K", "1M". */
fun shortAmount(amount: Long): String = when {
    amount >= 1_000_000 && amount % 1_000_000 == 0L -> "${amount / 1_000_000}M"
    amount >= 10_000 && amount % 1_000 == 0L -> "${amount / 1_000}K"
    else -> "%,d".format(amount)
}
