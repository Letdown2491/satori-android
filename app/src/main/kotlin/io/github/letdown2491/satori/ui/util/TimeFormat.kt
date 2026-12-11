package io.github.letdown2491.satori.ui.util

import android.icu.text.MeasureFormat
import android.icu.text.RelativeDateTimeFormatter
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.icu.util.ULocale
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalConfiguration
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/*
 * Times, dates, ages and durations in the reader's language (#67). Android's ICU formatters know
 * each language's words, abbreviations and word order, so none of this needs strings.xml. Pass
 * the locale from [appLocale], so the text follows the language chosen in Satori and not only the
 * phone's. Times are seconds since the epoch, as in Nostr events.
 */

/** The language Satori shows its text in. */
@Composable
@ReadOnlyComposable
fun appLocale(): Locale = LocalConfiguration.current.locales[0]

/** The age shown on posts: "45s", "5m", "3h", "2d", then [shortDate]. */
fun compactAge(
    epochSeconds: Long,
    locale: Locale,
    withTime: Boolean = true,
    nowMillis: Long = System.currentTimeMillis(),
): String {
    val diff = nowMillis - epochSeconds * 1000
    if (diff < 0) return shortDate(epochSeconds, locale, withTime, nowMillis)
    val seconds = diff / 1000
    val minutes = seconds / 60
    val hours = minutes / 60
    val days = hours / 24
    val measure = when {
        seconds < 60 -> Measure(seconds, MeasureUnit.SECOND)
        minutes < 60 -> Measure(minutes, MeasureUnit.MINUTE)
        hours < 24 -> Measure(hours, MeasureUnit.HOUR)
        days < 7 -> Measure(days, MeasureUnit.DAY)
        else -> return shortDate(epochSeconds, locale, withTime, nowMillis)
    }
    return MeasureFormat.getInstance(locale, MeasureFormat.FormatWidth.NARROW).format(measure)
}

/** How long ago, in words: "now", "5 min. ago", "3 hr. ago", "2 days ago", then [shortDate]. */
fun relativeAge(epochSeconds: Long, locale: Locale, nowMillis: Long = System.currentTimeMillis()): String {
    val seconds = (nowMillis / 1000 - epochSeconds).coerceAtLeast(0)
    val formatter = RelativeDateTimeFormatter.getInstance(
        ULocale.forLocale(locale), null, RelativeDateTimeFormatter.Style.SHORT,
        android.icu.text.DisplayContext.CAPITALIZATION_FOR_STANDALONE
    )
    val past = RelativeDateTimeFormatter.Direction.LAST
    return when {
        seconds < 60 -> formatter.format(RelativeDateTimeFormatter.Direction.PLAIN, RelativeDateTimeFormatter.AbsoluteUnit.NOW)
        seconds < 3600 -> formatter.format((seconds / 60).toDouble(), past, RelativeDateTimeFormatter.RelativeUnit.MINUTES)
        seconds < 86400 -> formatter.format((seconds / 3600).toDouble(), past, RelativeDateTimeFormatter.RelativeUnit.HOURS)
        seconds < 604800 -> formatter.format((seconds / 86400).toDouble(), past, RelativeDateTimeFormatter.RelativeUnit.DAYS)
        else -> shortDate(epochSeconds, locale, withTime = false, nowMillis = nowMillis)
    }
}

/** Month and day, with the time if [withTime], or with the year when it isn't this year. */
fun shortDate(
    epochSeconds: Long,
    locale: Locale,
    withTime: Boolean = false,
    nowMillis: Long = System.currentTimeMillis(),
): String {
    val skeleton = when {
        !sameYear(epochSeconds * 1000, nowMillis) -> "yMMMd"
        withTime -> "MMMdjmm"
        else -> "MMMd"
    }
    return format(epochSeconds, locale, skeleton)
}

/** The full date, with the time if [withTime]: "Dec 11, 2026" or "Dec 11, 2026, 9:41 AM". */
fun fullDate(epochSeconds: Long, locale: Locale, withTime: Boolean = false): String =
    format(epochSeconds, locale, if (withTime) "yMMMdjmm" else "yMMMd")

/** The time of day, in the locale's 12 or 24 hour clock. */
fun clockTime(epochSeconds: Long, locale: Locale): String = format(epochSeconds, locale, "jmm")

/** The time of day within the last day, else [shortDate] with the time. */
fun chatTime(epochSeconds: Long, locale: Locale, nowMillis: Long = System.currentTimeMillis()): String =
    if (nowMillis - epochSeconds * 1000 < 86_400_000) clockTime(epochSeconds, locale)
    else shortDate(epochSeconds, locale, withTime = true, nowMillis = nowMillis)

/** A length of time in its two largest units: "2d 3h", "4h 10m", "12m", "30s". */
fun durationText(millis: Long, locale: Locale): String {
    val totalSeconds = millis / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val measures = when {
        hours > 24 -> arrayOf(Measure(hours / 24, MeasureUnit.DAY), Measure(hours % 24, MeasureUnit.HOUR))
        hours > 0 -> arrayOf(Measure(hours, MeasureUnit.HOUR), Measure(minutes, MeasureUnit.MINUTE))
        minutes > 0 -> arrayOf(Measure(minutes, MeasureUnit.MINUTE))
        else -> arrayOf(Measure(totalSeconds, MeasureUnit.SECOND))
    }
    return MeasureFormat.getInstance(locale, MeasureFormat.FormatWidth.NARROW).formatMeasures(*measures)
}

private fun format(epochSeconds: Long, locale: Locale, skeleton: String): String =
    SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, skeleton), locale).format(Date(epochSeconds * 1000))

private fun sameYear(aMillis: Long, bMillis: Long): Boolean {
    val cal = Calendar.getInstance()
    cal.timeInMillis = aMillis
    val year = cal.get(Calendar.YEAR)
    cal.timeInMillis = bMillis
    return cal.get(Calendar.YEAR) == year
}
