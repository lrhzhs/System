package dev.cascade.launcher.ui

import android.view.View
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Real Android views (layoutlib): does content that doesn't fit become reachable? */
class WidgetScrollTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_6)

    private val width = 1000
    private val height = 800

    private fun layOut(v: View) {
        v.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        v.layout(0, 0, width, height)
    }

    @Test
    fun tallWidgetCanBeScrolled() {
        val context = paparazzi.context
        // A calendar widget with many entries and no list of its own.
        val calendar = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            repeat(40) { i -> addView(TextView(context).apply { text = "Event $i"; textSize = 18f }) }
        }
        val frame = scrollableWidgetFrame(context, calendar)
        layOut(frame)

        assertTrue("content should be taller than the window", calendar.height > height)
        assertTrue("the window should scroll down", frame.canScrollVertically(1))
        frame.scrollTo(0, calendar.height)
        assertEquals("scrolls to the very last entry", calendar.height - height, frame.scrollY)
    }

    @Test
    fun widgetWithOwnListKeepsScrollingItself() {
        val context = paparazzi.context
        // An agenda widget built on a ListView (like RemoteViews collection widgets).
        val list = ListView(context).apply {
            adapter = ArrayAdapter(context, android.R.layout.simple_list_item_1, List(100) { "Task $it" })
        }
        val frame = scrollableWidgetFrame(context, list)
        layOut(frame)

        assertEquals("list fills exactly the window", height, list.height)
        assertFalse("frame itself does not scroll", frame.canScrollVertically(1))
        assertTrue("the list scrolls on its own", list.canScrollVertically(1))
    }
}
