package dev.cascade.launcher.ui

import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import dev.cascade.launcher.R
import dev.cascade.launcher.data.FontStyle

/*
 * The typefaces are part of the app (open licence, see assets/licenses), Latin letters only;
 * for any other script Android falls back to its own font, letter by letter.
 */
private val Rounded = FontFamily(
    Font(R.font.nunito_300, FontWeight.Light), Font(R.font.nunito_400, FontWeight.Normal),
    Font(R.font.nunito_600, FontWeight.SemiBold), Font(R.font.nunito_700, FontWeight.Bold),
)
private val Serif = FontFamily(
    Font(R.font.lora_400, FontWeight.Normal), Font(R.font.lora_500, FontWeight.Medium),
    Font(R.font.lora_600, FontWeight.SemiBold), Font(R.font.lora_700, FontWeight.Bold),
)
private val Modern = FontFamily(
    Font(R.font.grotesk_300, FontWeight.Light), Font(R.font.grotesk_400, FontWeight.Normal),
    Font(R.font.grotesk_500, FontWeight.Medium), Font(R.font.grotesk_700, FontWeight.Bold),
)
private val Hand = FontFamily(Font(R.font.hand_400, FontWeight.Normal))

internal val FontStyle.family: FontFamily
    get() = when (this) {
        FontStyle.SYSTEM -> FontFamily.Default
        FontStyle.ROUNDED -> Rounded
        FontStyle.SERIF -> Serif
        FontStyle.MODERN -> Modern
        FontStyle.HAND -> Hand
    }

/** Evens out how large the typefaces look at the same size. */
internal val FontStyle.scale: Float
    get() = when (this) {
        FontStyle.HAND -> 1.10f
        FontStyle.SERIF, FontStyle.MODERN -> 0.96f
        else -> 1f
    }

val LocalFont = staticCompositionLocalOf<FontFamily> { FontFamily.Default }

/** [this] in the chosen typeface, unless it already asks for one. */
@Composable
internal fun TextStyle.themed(): TextStyle = if (fontFamily != null) this else copy(fontFamily = LocalFont.current)

/** Every text in the launcher goes through here, so the chosen typeface applies everywhere. */
@Composable
internal fun Text(
    text: String,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    textAlign: TextAlign? = null,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    style: TextStyle = LocalTextStyle.current,
) = androidx.compose.material3.Text(
    text = text, modifier = modifier, maxLines = maxLines, overflow = overflow, softWrap = softWrap, textAlign = textAlign,
    onTextLayout = onTextLayout, style = style.themed(),
)
