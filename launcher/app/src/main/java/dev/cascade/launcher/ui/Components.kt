package dev.cascade.launcher.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.text.format.DateFormat
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import dev.cascade.launcher.R
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Date
import java.util.Locale


data class BatteryInfo(val percent: Int, val charging: Boolean)

/** Live battery level from the sticky ACTION_BATTERY_CHANGED broadcast (no permission). */
@Composable
fun rememberBattery(): BatteryInfo? {
    val context = LocalContext.current
    var info by remember { mutableStateOf<BatteryInfo?>(null) }
    DisposableEffect(context) {
        fun parse(i: Intent): BatteryInfo? {
            val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            if (level < 0 || scale <= 0) return null
            val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
            return BatteryInfo(level * 100 / scale, charging)
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                info = parse(i)
            }
        }
        runCatching {
            ContextCompat.registerReceiver(
                context, receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }.getOrNull()?.let { info = parse(it) }
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }
    return info
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ClockHeader(battery: BatteryInfo?, onClick: () -> Unit, onLongClick: () -> Unit) {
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
    val date = remember(now) {
        val locale = Locale.getDefault()
        SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM"), locale).format(Date(now))
    }
    Column(
        Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(start = 24.dp, end = 24.dp, top = 56.dp, bottom = 28.dp),
    ) {
        val hour = remember(now) { java.util.Calendar.getInstance().apply { timeInMillis = now }.get(java.util.Calendar.HOUR_OF_DAY) }
        Text(
            stringResource(greetingFor(hour)),
            style = TextStyle(color = Ink.copy(alpha = 0.8f), fontSize = 17.sp, letterSpacing = 0.5.sp, shadow = LabelShadow),
        )
        Text(time, style = TextStyle(color = Ink, fontSize = 68.sp, fontWeight = FontWeight.ExtraLight, shadow = LabelShadow))
        Text(date, style = TextStyle(color = Ink.copy(alpha = 0.85f), fontSize = 18.sp, shadow = LabelShadow))
        if (battery != null) {
            Text(
                text = stringResource(
                    if (battery.charging) R.string.battery_charging else R.string.battery,
                    battery.percent,
                ),
                modifier = Modifier.padding(top = 4.dp),
                style = TextStyle(color = Dim, fontSize = 16.sp, shadow = LabelShadow),
            )
        }
    }
}

/** Current time; replaced by a fixed clock in screenshot tests. */
val LocalClock = staticCompositionLocalOf<() -> Long> { System::currentTimeMillis }

/** Today's date (ISO) according to [LocalClock]; goals and counters are kept per day. */
@Composable
internal fun todayIso(): String =
    java.time.Instant.ofEpochMilli(LocalClock.current()).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString()

internal fun greetingFor(hour: Int): Int = when (hour) {
    in 5..10 -> R.string.greeting_morning
    in 11..16 -> R.string.greeting_day
    in 17..21 -> R.string.greeting_evening
    else -> R.string.greeting_night
}

@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text.uppercase(),
        modifier = modifier.padding(start = 24.dp, top = 28.dp, bottom = 8.dp),
        style = TextStyle(color = Dim, fontSize = 12.sp, fontWeight = FontWeight.Medium, letterSpacing = 1.5.sp),
    )
}

/** Small rounded button; filled white when [selected]. */
@Composable
fun Pill(
    text: String,
    selected: Boolean = false,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Text(
        text = text,
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) Accent else Ink.copy(alpha = if (LocalPalette.current.shadowed) 0.16f else 0.10f))
            .clickable(enabled = enabled, onClick = onClick)
            .then(if (enabled) Modifier else Modifier.alpha(0.4f))
            .padding(horizontal = 14.dp, vertical = 8.dp),
        style = TextStyle(
            color = if (selected) OnAccent else Ink,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
        ),
    )
}

@Composable
fun BodyText(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier, style = TextStyle(color = Dim, fontSize = 14.sp, lineHeight = 20.sp))
}

/** Full-screen layer with a title row, an optional back arrow and a round close button. */
@Composable
fun FullScreenOverlay(
    title: String,
    onClose: () -> Unit,
    onBack: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .background(OverlayColor)
            // Swallow touches so the page underneath doesn't react.
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .systemBarsPadding(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = if (onBack != null) 8.dp else 24.dp, end = 16.dp, top = 20.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                RoundIconButton("‹", stringResource(R.string.back), onBack)
                Spacer(Modifier.width(8.dp))
            }
            Text(
                title,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                style = TextStyle(color = Ink, fontSize = 30.sp, fontWeight = FontWeight.Normal, letterSpacing = (-0.5).sp),
            )
            RoundIconButton("✕", stringResource(R.string.close), onClose)
        }
        content()
    }
}

/** 40 dp round button with a single glyph. */
@Composable
fun RoundIconButton(glyph: String, description: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(Ink.copy(alpha = 0.08f))
            .clickable(onClickLabel = description, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(glyph, style = TextStyle(color = Ink, fontSize = if (glyph == "‹") 26.sp else 16.sp))
    }
}

fun formatMinuteOfDay(minuteOfDay: Int): String =
    LocalTime.of(minuteOfDay / 60, minuteOfDay % 60)
        .format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(Locale.getDefault()))

@Composable
fun SearchField(query: String, onQueryChange: (String) -> Unit, onGo: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(Ink.copy(alpha = 0.10f))
            .padding(horizontal = 20.dp, vertical = 14.dp),
    ) {
        if (query.isEmpty()) {
            Text(stringResource(R.string.search_hint), style = TextStyle(color = Dim, fontSize = 18.sp))
        }
        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            singleLine = true,
            textStyle = TextStyle(color = Ink, fontSize = 18.sp),
            cursorBrush = SolidColor(Ink),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Text,
                imeAction = ImeAction.Go,
            ),
            keyboardActions = KeyboardActions(onGo = { onGo() }),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
