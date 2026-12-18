package dev.cascade.launcher.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.text.format.DateFormat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.runtime.key
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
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
            .padding(start = 24.dp, end = 24.dp, top = 52.dp, bottom = 26.dp),
    ) {
        val hour = remember(now) { java.util.Calendar.getInstance().apply { timeInMillis = now }.get(java.util.Calendar.HOUR_OF_DAY) }
        Text(
            stringResource(greetingFor(hour)).uppercase(),
            style = TextStyle(
                color = Ink.copy(alpha = 0.72f), fontSize = 13.sp, fontWeight = FontWeight.Medium,
                letterSpacing = 2.2.sp, shadow = LabelShadow,
            ),
        )
        RollingText(
            time,
            TextStyle(
                color = Ink, fontSize = 76.sp, fontWeight = FontWeight.Thin, letterSpacing = (-1.5).sp,
                fontFeatureSettings = "tnum", shadow = LabelShadow,
            ),
            Modifier.padding(top = 2.dp),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(date, style = TextStyle(color = Ink.copy(alpha = 0.88f), fontSize = 17.sp, shadow = LabelShadow))
            if (battery != null) {
                Text(
                    "  ·  ",
                    style = TextStyle(color = Dim, fontSize = 15.sp, shadow = LabelShadow),
                )
                Text(
                    text = stringResource(
                        if (battery.charging) R.string.battery_charging else R.string.battery,
                        battery.percent,
                    ),
                    maxLines = 1,
                    style = TextStyle(color = Dim, fontSize = 15.sp, shadow = LabelShadow),
                )
            }
        }
    }
}

/**
 * Text whose characters roll when they change: the old one slides up and out while the new
 * one comes in from below. Used for the clock.
 */
@Composable
fun RollingText(text: String, style: TextStyle, modifier: Modifier = Modifier) {
    Row(modifier) {
        text.forEachIndexed { i, ch ->
            key(i) {
                AnimatedContent(
                    targetState = ch,
                    transitionSpec = {
                        (slideInVertically(Motion.arriveOffset) { it / 2 } + fadeIn(tween(220))) togetherWith
                            (slideOutVertically(tween(220)) { -it / 2 } + fadeOut(tween(160))) using
                            SizeTransform(clip = false)
                    },
                    label = "roll",
                ) { c -> Text(c.toString(), style = style) }
            }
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
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.94f else 1f, Motion.press, label = "pill")
    val shape = RoundedCornerShape(50)
    val fill by animateColorAsState(if (selected) Accent else Color.Transparent, label = "pillFill")
    val textColor by animateColorAsState(if (selected) OnAccent else Ink, label = "pillText")
    Text(
        text = text,
        modifier = modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .then(if (selected) Modifier.clip(shape) else Modifier.glass(shape))
            .background(fill)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, onClick = onClick)
            .then(if (enabled) Modifier else Modifier.alpha(0.4f))
            .padding(horizontal = 15.dp, vertical = 8.dp),
        style = TextStyle(
            color = textColor,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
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
                style = TextStyle(color = Ink, fontSize = 30.sp, fontWeight = FontWeight.Light, letterSpacing = (-0.6).sp),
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
            .glass(CircleShape)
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
            .glass(RoundedCornerShape(28.dp))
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

/**
 * The launcher's one surface style: translucent glass tinted by the theme, a soft top sheen
 * and a hairline edge. [strong] is nearly opaque, for things floating above everything.
 * (No backdrop blur: Compose can't blur what's behind a view cheaply, and the scene already
 * reads well through the tint.)
 */
@Composable
fun Modifier.glass(shape: Shape = RoundedCornerShape(24.dp), strong: Boolean = false, elevation: Dp = 0.dp): Modifier {
    val p = LocalPalette.current
    val sheen = if (p.isLight) Color.White.copy(alpha = 0.5f) else Color.White.copy(alpha = if (p.shadowed) 0.07f else 0.04f)
    return this
        .then(if (elevation > 0.dp) Modifier.shadow(elevation, shape, ambientColor = Color.Black, spotColor = Color.Black) else Modifier)
        .clip(shape)
        .background(if (strong) p.glassStrong else p.glass)
        .background(Brush.verticalGradient(0f to sheen, 0.6f to Color.Transparent))
        .border(1.dp, p.hairline, shape)
}

/** Card with the glass style and comfortable padding. */
@Composable
fun GlassCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.glass(RoundedCornerShape(24.dp)).padding(16.dp), content = content)
}

/**
 * Long-press menu in the glass style. Material's menu already scales and fades out of the
 * row that was pressed; this gives it rounded glass, a hairline and a soft shadow.
 */
@Composable
fun GlassMenu(expanded: Boolean, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalPalette.current
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(22.dp),
        containerColor = p.glassStrong.copy(alpha = 1f),
        tonalElevation = 0.dp,
        shadowElevation = 16.dp,
        border = BorderStroke(1.dp, p.hairline),
        content = content,
    )
}

/** One menu line with an optional icon. */
@Composable
fun GlassMenuItem(label: String, icon: ImageVector? = null, danger: Boolean = false, onClick: () -> Unit) {
    val color = if (danger) Color(0xFFFF8A80) else Ink
    DropdownMenuItem(
        text = { Text(label, style = TextStyle(color = color, fontSize = 15.sp)) },
        leadingIcon = icon?.let { { Icon(it, contentDescription = null, tint = color.copy(alpha = 0.8f), modifier = Modifier.size(20.dp)) } },
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 2.dp),
    )
}
