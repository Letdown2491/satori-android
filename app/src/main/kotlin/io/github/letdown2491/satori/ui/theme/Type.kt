package io.github.letdown2491.satori.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.letdown2491.satori.R

// Both fonts ship with the app, so showing text never makes a network request.
// Each is one variable font file, so every weight has to be listed.
@OptIn(ExperimentalTextApi::class)
private fun variableFont(resId: Int, weight: FontWeight) = Font(
    resId = resId,
    weight = weight,
    variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight))
)

private val Inter = FontFamily(
    listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold)
        .map { variableFont(R.font.inter, it) }
)

private val SourceSerif4 = FontFamily(
    listOf(FontWeight.Normal, FontWeight.SemiBold, FontWeight.Bold)
        .map { variableFont(R.font.source_serif_4, it) }
)

/** Article titles: 21sp on 27sp lines, or larger with large text. */
val Typography.articleTitle: TextStyle
    get() = titleLarge.copy(
        fontFamily = SourceSerif4,
        fontWeight = FontWeight.SemiBold,
        fontSize = titleLarge.fontSize * 1.05f,
        lineHeight = 1.29.em
    )

/** Post author names: 15sp, or larger with large text. */
val Typography.authorName: TextStyle
    get() = titleMedium.copy(fontSize = titleMedium.fontSize * 0.9375f)

/** The main post in a thread: 19sp on 27sp lines, or larger with large text. */
val Typography.mainPost: TextStyle
    get() = bodyLarge.copy(fontSize = bodyLarge.fontSize * 1.1875f, lineHeight = 1.42.em)

/** Quoted posts: 15sp on 21sp lines, or larger with large text. */
val Typography.quotedPost: TextStyle
    get() = bodyLarge.copy(fontSize = bodyLarge.fontSize * 0.9375f, lineHeight = 1.4.em)

internal fun satoriTypography(isLargeText: Boolean): Typography {
    val extra = if (isLargeText) 2 else 0
    fun size(sp: Int) = (sp + extra).sp
    val base = Typography()
    return Typography(
        displayLarge = base.displayLarge.copy(fontFamily = Inter),
        displayMedium = base.displayMedium.copy(fontFamily = Inter),
        displaySmall = base.displaySmall.copy(fontFamily = Inter),
        headlineLarge = base.headlineLarge.copy(fontFamily = Inter),
        headlineMedium = base.headlineMedium.copy(fontFamily = Inter),
        headlineSmall = base.headlineSmall.copy(fontFamily = Inter),
        titleLarge = TextStyle(fontFamily = Inter, fontSize = size(20), fontWeight = FontWeight.SemiBold),
        titleMedium = TextStyle(fontFamily = Inter, fontSize = size(16), fontWeight = FontWeight.SemiBold),
        titleSmall = TextStyle(fontFamily = Inter, fontSize = size(15), fontWeight = FontWeight.Medium),
        bodyLarge = TextStyle(fontFamily = Inter, fontSize = size(16), lineHeight = size(23)),
        bodyMedium = TextStyle(fontFamily = Inter, fontSize = size(14)),
        bodySmall = TextStyle(fontFamily = Inter, fontSize = size(13)),
        labelLarge = base.labelLarge.copy(fontFamily = Inter),
        labelMedium = base.labelMedium.copy(fontFamily = Inter),
        labelSmall = TextStyle(fontFamily = Inter, fontSize = size(12))
    )
}
