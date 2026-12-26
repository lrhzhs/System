package dev.cascade.launcher.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import dev.cascade.launcher.HomeItem
import kotlinx.coroutines.delay
import kotlin.math.abs

/**
 * Moving favorites with the finger: hold one (its menu opens as always), then keep the finger
 * down and pull. The others make room; letting go saves the new place.
 */
class HomeDrag(internal val list: LazyListState, private val columns: Int) {
    /** What is being moved, or null. */
    var key by mutableStateOf<String?>(null)
        private set
    /** The finger, in the list's coordinates. */
    var finger by mutableStateOf(Offset.Zero)
        private set
    /** The order shown while moving, and until the saved one has arrived. */
    var order by mutableStateOf<List<HomeItem>?>(null)
        private set
    private var from = -1
    internal var saved: List<HomeItem> = emptyList()
    internal var onMove: (String, Int) -> Unit = { _, _ -> }

    private val items get() = order ?: saved

    /** The favorite at this place; [nearest] also accepts the closest one beside it. */
    private fun indexAt(p: Offset, nearest: Boolean): Int? {
        val info = list.layoutInfo
        val y = p.y + info.viewportStartOffset
        val hit = info.visibleItemsInfo.mapNotNull { row ->
            val index = firstIndexOf(row.key as? String ?: return@mapNotNull null) ?: return@mapNotNull null
            val distance = maxOf(row.offset - y, y - (row.offset + row.size), 0f)
            index to distance
        }.minByOrNull { it.second } ?: return null
        if (hit.second > 0f && !nearest) return null
        val width = info.viewportSize.width - left - right
        val column = ((p.x - left) / (width / columns)).toInt().coerceIn(0, columns - 1)
        val index = hit.first + column
        return if (nearest) index.coerceAtMost(items.lastIndex) else index.takeIf { it <= items.lastIndex }
    }

    private fun firstIndexOf(rowKey: String): Int? =
        if (columns > 1) rowKey.takeIf { it.startsWith(GRID_ROW) }?.removePrefix(GRID_ROW)?.toIntOrNull()?.times(columns)
        else items.indexOfFirst { it.key == rowKey }.takeIf { it >= 0 }

    internal fun itemAt(p: Offset): String? = indexAt(p, nearest = false)?.let { items[it].key }

    internal fun start(key: String, at: Offset) {
        order = saved
        from = saved.indexOfFirst { it.key == key }
        finger = at
        this.key = key
    }

    /** True if the item changed its place. */
    internal fun moveTo(p: Offset): Boolean {
        finger = p
        val now = order ?: return false
        val at = now.indexOfFirst { it.key == key }
        val to = indexAt(p, nearest = true) ?: return false
        if (at < 0 || to == at) return false
        // Otherwise the list would follow its first row to that row's new place.
        list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        order = now.toMutableList().apply { add(to, removeAt(at)) }
        return true
    }

    internal fun drop() {
        val moved = key ?: return
        val to = order?.indexOfFirst { it.key == moved } ?: -1
        key = null
        if (from >= 0 && to >= 0 && to != from) onMove(moved, to - from) else order = null
    }

    internal fun settled() { if (key == null) order = null }

    /** How far to scroll per second because the finger is close to an edge; 0 = not. */
    internal fun edgeSpeed(zone: Float): Float {
        if (key == null) return 0f
        val bottom = list.layoutInfo.viewportSize.height - finger.y
        return when {
            finger.y < zone -> -(1f - finger.y.coerceAtLeast(0f) / zone)
            bottom < zone -> 1f - bottom.coerceAtLeast(0f) / zone
            else -> 0f
        } * zone * 9f
    }

    /** Room kept free beside the items (A–Z rail), in pixels; the columns lie between. */
    internal var left = 0f
    internal var right = 0f

    companion object { const val GRID_ROW = "grid:" }
}

/** Set on the home page only; everywhere else nothing can be moved. */
val LocalHomeDrag = compositionLocalOf<HomeDrag?> { null }

@Composable
internal fun rememberHomeDrag(list: LazyListState, columns: Int, saved: List<HomeItem>, onMove: (String, Int) -> Unit): HomeDrag {
    val drag = remember(list, columns) { HomeDrag(list, columns) }
    drag.saved = saved
    drag.onMove = onMove
    // Keep showing the new order until it is saved, or fall back to what is.
    LaunchedEffect(drag, drag.key, saved) {
        val shown = drag.order
        if (drag.key == null && shown != null) {
            if (shown.map { it.key } != saved.map { it.key }) delay(1_000)
            drag.settled()
        }
    }
    val zone = with(LocalDensity.current) { 88.dp.toPx() }
    val haptics = LocalHapticFeedback.current
    // Runs only while the finger is at an edge, not during the whole move.
    val atEdge by remember(drag, zone) { derivedStateOf { drag.edgeSpeed(zone) != 0f } }
    LaunchedEffect(drag, atEdge) {
        if (!atEdge) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val step = drag.edgeSpeed(zone) * (now - last) / 1e9f
            last = now
            if (abs(step) > 0f && list.scrollBy(step) != 0f && drag.moveTo(drag.finger)) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
        }
    }
    return drag
}

/** Watches for hold-and-pull before the rows see the finger; anything else is left to them. */
@Composable
internal fun Modifier.homeDrag(drag: HomeDrag): Modifier {
    val haptics = LocalHapticFeedback.current
    return pointerInput(drag) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val key = drag.itemAt(down.position) ?: return@awaitEachGesture
            val letGo = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (true) {
                    val e = awaitPointerEvent(PointerEventPass.Initial)
                    val c = e.changes.firstOrNull { it.id == down.id }
                    if (c == null || !c.pressed || e.changes.size > 1 || (c.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                }
                true
            }
            if (letGo != null) return@awaitEachGesture
            try {
                while (true) {
                    val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                    if (!c.pressed) break
                    if (drag.key == null) {
                        if ((c.position - down.position).getDistance() <= viewConfiguration.touchSlop * 1.5f) continue
                        drag.start(key, c.position)
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                    c.consume()
                    if (drag.moveTo(c.position)) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
            } finally {
                drag.drop()
            }
        }
    }
}

/** The place the moved item came from stays visible, but faint. */
@Composable
internal fun Modifier.dragSource(key: String): Modifier {
    val drag = LocalHomeDrag.current ?: return this
    return graphicsLayer { alpha = if (drag.key == key) 0.25f else 1f }
}

/** Whether a long-press menu is open; pulling the item away closes it. */
@Composable
internal fun rememberMenuOpen(): MutableState<Boolean> {
    val open = remember { mutableStateOf(false) }
    val moving = LocalHomeDrag.current?.key != null
    LaunchedEffect(moving) { if (moving) open.value = false }
    return open
}

/** The icon under the finger. */
@Composable
internal fun DraggedItem(drag: HomeDrag, loadIcon: IconLoader) {
    val item = drag.order?.firstOrNull { it.key == drag.key } ?: return
    val size = 64.dp
    Box(
        Modifier.size(size).graphicsLayer {
            translationX = drag.finger.x - this.size.width / 2
            translationY = drag.finger.y - this.size.height * 0.75f // a bit above, so the finger doesn't hide it
            scaleX = 1.1f
            scaleY = 1.1f
        },
    ) {
        when (item) {
            is HomeItem.App -> AppIcon(item.app, size, loadIcon)
            is HomeItem.FolderItem -> FolderTile(item.apps, loadIcon, size)
        }
    }
}
