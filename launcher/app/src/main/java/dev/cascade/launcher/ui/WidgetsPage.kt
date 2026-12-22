package dev.cascade.launcher.ui

import dev.cascade.launcher.data.WidgetSlot
import android.view.Gravity
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import android.widget.TextView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import dev.cascade.launcher.R
import dev.cascade.launcher.data.LauncherSettings

/** Left page: widgets from other apps (task list, notes, ...), stacked vertically. */
@Composable
internal fun WidgetsPage(
    settings: LauncherSettings,
    widgets: WidgetController,
    edits: LauncherEdits,
    onAdd: () -> Unit,
) {
    var editing by remember { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 8.dp, top = 40.dp, bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.page_widgets),
                modifier = Modifier.weight(1f),
                style = TextStyle(color = Ink, fontSize = 32.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.8).sp),
            )
            if (settings.widgets.isNotEmpty()) {
                Pill(stringResource(if (editing) R.string.done else R.string.edit), selected = editing) { editing = !editing }
            }
        }

        if (settings.widgets.isEmpty()) {
            BodyText(stringResource(R.string.widgets_empty), Modifier.padding(horizontal = 8.dp, vertical = 8.dp))
        }

        settings.widgets.forEachIndexed { index, id ->
            key(id) {
                val height = settings.widgetHeights[id] ?: widgets.defaultHeightDp(id)
                WidgetCard(id, height, widgets)
                if (editing) {
                    Row(
                        Modifier.fillMaxWidth().padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (index > 0) Pill("↑") { edits.moveWidget(id, -1) }
                        if (index < settings.widgets.lastIndex) Pill("↓") { edits.moveWidget(id, +1) }
                        Pill(stringResource(R.string.widget_shorter)) { edits.setWidgetHeight(id, height - 48) }
                        Pill(stringResource(R.string.widget_taller)) { edits.setWidgetHeight(id, height + 48) }
                        Pill(stringResource(R.string.remove)) { widgets.remove(id) }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }

        Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
            Pill("+  " + stringResource(R.string.add_widget), onClick = onAdd)
        }
        Spacer(Modifier.height(32.dp))
    }
}

/** Hosts another app's widget view at [heightDp] and full width. */
@Composable
internal fun WidgetCard(id: Int, heightDp: Int, widgets: WidgetController) {
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .height(heightDp.dp)
            .glass(RoundedCornerShape(22.dp)),
    ) {
        val widthDp = maxWidth.value.toInt()
        LaunchedEffect(id, widthDp, heightDp) { widgets.resize(id, widthDp, heightDp) }
        AndroidView(
            factory = { context ->
                scrollableWidgetFrame(
                    context,
                    widgets.createView(context, id) ?: TextView(context).apply {
                        text = context.getString(R.string.widget_unavailable)
                        setTextColor(android.graphics.Color.GRAY)
                        gravity = Gravity.CENTER
                    },
                )
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/**
 * Lets a widget show more than fits in its box.
 *
 * - Widgets whose content is taller than the box (e.g. a calendar with many entries) become
 *   scrollable.
 * - Widgets that already scroll by themselves (agenda / task lists) get exactly the box height
 *   thanks to `fillViewport`, so their own list keeps scrolling and this frame stays still.
 */
internal fun scrollableWidgetFrame(context: Context, content: View): ScrollView =
    ScrollView(context).apply {
        isFillViewport = true
        isVerticalScrollBarEnabled = true
        overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        addView(content, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

/** Small window above the home page's round button, showing the quick widget. */
@Composable
internal fun QuickWidgetPopup(id: Int, widgets: WidgetController, onChange: () -> Unit, onClose: () -> Unit) {
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.55f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose)
            .systemBarsPadding(),
    ) {
        // As tall as the screen allows above the round button (bottom 96dp, header ~60dp,
        // top margin 48dp), capped so it still feels like a small window on tablets.
        val widgetHeight = (maxHeight.value.toInt() - 96 - 60 - 48 - 24).coerceIn(240, 640)
        Column(
            Modifier
                .align(Alignment.BottomEnd)
                .padding(start = 16.dp, end = 16.dp, bottom = 96.dp)
                .fillMaxWidth()
                .glass(RoundedCornerShape(28.dp), strong = true, elevation = 20.dp)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .padding(12.dp),
        ) {
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    widgets.label(id) ?: stringResource(R.string.quick_widget_title),
                    modifier = Modifier.weight(1f),
                    style = TextStyle(color = Ink, fontSize = 17.sp),
                )
                Pill(stringResource(R.string.change), onClick = onChange)
                Spacer(Modifier.padding(4.dp))
                Pill(stringResource(R.string.close), onClick = onClose)
            }
            WidgetCard(id, widgetHeight, widgets)
        }
    }
}

private fun WidgetProviderEntry.looksLikeTasks(): Boolean {
    val text = "$appLabel $label".lowercase()
    return listOf("forest", "task", "aufgabe", "frog", "frosch", "todo", "to-do").any { it in text }
}

/** List of every widget offered by installed apps. */
@Composable
internal fun WidgetPickerScreen(widgets: WidgetController, slot: WidgetSlot, onClose: () -> Unit) {
    val providers = remember(slot) {
        val all = widgets.providers()
        // For the Today card, task apps come first, and among them widgets with a setup
        // screen (where "important only" can usually be chosen).
        if (slot == WidgetSlot.TODAY) all.sortedWith(compareByDescending<WidgetProviderEntry> { it.looksLikeTasks() }.thenByDescending { it.configurable }) else all
    }
    FullScreenOverlay(
        title = stringResource(
            when (slot) {
                WidgetSlot.QUICK -> R.string.choose_quick_widget
                WidgetSlot.TODAY -> R.string.choose_today_widget
                WidgetSlot.PAGE -> R.string.choose_widget
            },
        ),
        onClose = onClose,
    ) {
        if (providers.isEmpty()) {
            BodyText(stringResource(R.string.no_widgets), Modifier.padding(24.dp))
        }
        LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
            providers.groupBy { it.appLabel }.forEach { (app, entries) ->
                item(key = "app:$app") { SectionHeader(app) }
                items(entries, key = { it.key }) { entry ->
                    Column(
                        Modifier
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .fillMaxWidth()
                            .glass(RoundedCornerShape(20.dp))
                            .clickable {
                                widgets.add(entry, slot)
                                onClose()
                            }
                            .padding(horizontal = 16.dp, vertical = 13.dp),
                    ) {
                        Text(entry.label, style = TextStyle(color = Ink, fontSize = 18.sp))
                        Text("${entry.widthDp} × ${entry.heightDp} dp", style = TextStyle(color = Dim, fontSize = 13.sp))
                        if (slot == WidgetSlot.TODAY && entry.configurable) {
                            Text(stringResource(R.string.widget_has_setup), style = TextStyle(color = Accent, fontSize = 13.sp))
                        }
                    }
                }
            }
        }
    }
}
