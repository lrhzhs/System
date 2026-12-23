package dev.cascade.launcher.ui

import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cascade.launcher.R
import dev.cascade.launcher.data.ClockStyle
import dev.cascade.launcher.data.timeInWords
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.ZoneId
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay

/** Greeting, clock in the chosen [style], date and battery. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ClockHeader(style: ClockStyle, battery: BatteryInfo?, onClick: () -> Unit, onLongClick: () -> Unit) {
    val context = LocalContext.current
    val clock = LocalClock.current
    var now by remember { mutableLongStateOf(clock()) }
    LaunchedEffect(clock) {
        while (true) {
            now = clock()
            delay(60_000 - now % 60_000)
        }
    }
    val time = remember(now) { DateFormat.getTimeFormat(context).format(Date(now)) }
    val local = remember(now) { Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()) }
    val date = remember(now) {
        val locale = Locale.getDefault()
        SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM"), locale).format(Date(now))
    }
    val haptics = LocalHapticFeedback.current
    Column(
        Modifier
            .fillMaxWidth()
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
                onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); onLongClick() },
            )
            .padding(start = 24.dp, end = 24.dp, top = if (style == ClockStyle.COMPACT) 36.dp else 52.dp, bottom = 26.dp),
    ) {
        if (style == ClockStyle.ANALOG) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AnalogClock(local.hour, local.minute, 132.dp, Modifier.semantics { contentDescription = time })
                Spacer(Modifier.width(22.dp))
                Column {
                    Greeting(local.hour)
                    Text(date, Modifier.padding(top = 4.dp), style = TextStyle(color = Ink, fontSize = 20.sp, lineHeight = 25.sp, shadow = LabelShadow))
                    if (battery != null) Text(batteryText(battery), Modifier.padding(top = 4.dp), style = smallLine())
                }
            }
            return@Column
        }
        if (style != ClockStyle.COMPACT) Greeting(local.hour)
        when (style) {
            ClockStyle.STACKED -> {
                val h = shownHour(DateFormat.is24HourFormat(context), local.hour)
                val big = TextStyle(
                    fontSize = 108.sp, lineHeight = 108.sp, fontWeight = FontWeight.Bold, letterSpacing = (-4).sp,
                    fontFeatureSettings = "tnum", shadow = LabelShadow,
                )
                Column(Modifier.padding(top = 8.dp, bottom = 14.dp).semantics { contentDescription = time }) {
                    RollingText("%02d".format(h), big.copy(color = Ink), Modifier.tight(86.dp))
                    RollingText("%02d".format(local.minute), big.copy(color = Accent), Modifier.tight(86.dp))
                }
            }
            ClockStyle.WORDS -> Text(
                timeInWords(local.hour, local.minute, stringResource(R.string.clock_words_language) == "de"),
                Modifier.padding(top = 6.dp, bottom = 10.dp).semantics { contentDescription = time },
                style = TextStyle(color = Ink, fontSize = 46.sp, lineHeight = 50.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.8).sp, shadow = LabelShadow),
            )
            ClockStyle.COMPACT -> RollingText(
                time,
                TextStyle(color = Ink, fontSize = 44.sp, fontWeight = FontWeight.Medium, letterSpacing = (-1.2).sp, fontFeatureSettings = "tnum", shadow = LabelShadow),
            )
            else -> RollingText(
                time,
                TextStyle(color = Ink, fontSize = 76.sp, fontWeight = FontWeight.Light, letterSpacing = (-3).sp, fontFeatureSettings = "tnum", shadow = LabelShadow),
                Modifier.padding(top = 2.dp),
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(date, style = TextStyle(color = Ink.copy(alpha = 0.88f), fontSize = 17.sp, shadow = LabelShadow))
            if (battery != null) {
                Text("  ·  " + batteryText(battery), maxLines = 1, style = smallLine())
            }
        }
    }
}

/** Takes only [height], centred: typefaces leave very different room above and below digits. */
private fun Modifier.tight(height: Dp) = layout { measurable, constraints ->
    val p = measurable.measure(constraints)
    val h = (height * fontScale).roundToPx()
    layout(p.width, h) { p.place(0, (h - p.height) / 2) }
}

/** 0–23, or 1–12 on phones set to AM/PM. */
internal fun shownHour(is24: Boolean, hour: Int): Int = if (is24) hour else (hour + 11) % 12 + 1

@Composable
private fun Greeting(hour: Int) = Text(
    stringResource(greetingFor(hour)).uppercase(),
    style = TextStyle(color = Ink.copy(alpha = 0.72f), fontSize = 13.sp, fontWeight = FontWeight.Medium, letterSpacing = 2.2.sp, shadow = LabelShadow),
)

@Composable
private fun batteryText(b: BatteryInfo) = stringResource(if (b.charging) R.string.battery_charging else R.string.battery, b.percent)

@Composable
private fun smallLine() = TextStyle(color = Dim, fontSize = 15.sp, shadow = LabelShadow)

/** A calm dial: twelve marks, two hands, the minutes gone as an arc in the accent colour. */
@Composable
internal fun AnalogClock(hour: Int, minute: Int, size: Dp, modifier: Modifier = Modifier) {
    val ink = Ink
    val accent = Accent
    val face = if (LocalPalette.current.isLight) Color.White.copy(alpha = 0.6f) else Color.Black.copy(alpha = 0.22f)
    Canvas(modifier.size(size)) {
        val r = this.size.minDimension / 2
        val c = Offset(r, r)
        fun at(turn: Float, distance: Float): Offset {
            val a = turn * 2f * PI.toFloat()
            return c + Offset(sin(a), -cos(a)) * distance
        }
        drawCircle(face)
        val ring = r * 0.045f
        drawCircle(ink.copy(alpha = 0.16f), r - ring / 2, style = Stroke(ring))
        drawArc(
            accent, -90f, minute * 6f, false, Offset(ring / 2, ring / 2),
            androidx.compose.ui.geometry.Size(this.size.width - ring, this.size.height - ring), style = Stroke(ring, cap = StrokeCap.Round),
        )
        for (i in 0 until 12) {
            val main = i % 3 == 0
            drawLine(
                ink.copy(alpha = if (main) 0.85f else 0.35f), at(i / 12f, r * 0.84f), at(i / 12f, r * if (main) 0.72f else 0.78f),
                r * if (main) 0.035f else 0.022f, StrokeCap.Round,
            )
        }
        drawLine(ink, c, at((hour % 12 + minute / 60f) / 12f, r * 0.44f), r * 0.075f, StrokeCap.Round)
        drawLine(ink, c, at(minute / 60f, r * 0.64f), r * 0.045f, StrokeCap.Round)
        drawCircle(accent, r * 0.065f)
    }
}
