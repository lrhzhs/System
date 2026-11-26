package dev.cascade.launcher.ui

import android.content.ComponentName
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import dev.cascade.launcher.data.IconRenderer
import android.os.Process
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import dev.cascade.launcher.UiState
import dev.cascade.launcher.data.AppEntry
import org.junit.Rule
import org.junit.Test

class LauncherScreenshotTest {

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_6,
        theme = "android:Theme.Material.NoActionBar",
    )

    private val palette = listOf(
        0xFF4285F4, 0xFF34A853, 0xFFFBBC05, 0xFFEA4335, 0xFF8E24AA, 0xFF00897B,
        0xFFF4511E, 0xFF3949AB, 0xFF6D4C41, 0xFF039BE5, 0xFFD81B60, 0xFF7CB342,
    ).map { it.toInt() }

    private fun app(label: String, work: Boolean = false) = AppEntry(
        key = "com.example.${label.lowercase().replace(" ", "")}/.Main@${if (work) 10 else 0}",
        label = label,
        component = ComponentName("com.example.${label.lowercase().replace(" ", "")}", ".Main"),
        user = Process.myUserHandle(),
        isWorkProfile = work,
    )

    private val all = listOf(
        "Authenticator", "Banking", "Bluetooth", "Calculator", "Calendar", "Camera", "Chrome",
        "Clock", "Contacts", "Drive", "Files", "Fitness", "Gallery", "Gmail", "Keep Notes",
        "Maps", "Messages", "Music", "News", "Notes", "Phone", "Photos", "Play Store",
        "Podcasts", "Recorder", "Settings", "Signal", "Slack", "Spotify", "Teams",
        "Translate", "Wallet", "Weather", "YouTube",
    ).map { app(it, work = it == "Slack" || it == "Teams") }
    private val byLabel = all.associateBy { it.label }
    private val favorites = listOf("Phone", "Messages", "Camera", "Maps", "Spotify").map { byLabel.getValue(it) }
    private val hidden = listOf(app("Diary"), app("Vault"))

    private val baseState = UiState(
        loaded = true,
        favorites = favorites,
        apps = all,
        favoriteKeys = favorites.map { it.key }.toSet(),
    )

    /** Apps that, like many older apps, ship no monochrome layer -> grey fallback. */
    private val noMonochrome = setOf("Banking", "Signal", "Slack", "Teams")

    /** Stand-in for an app's glyph: the initial inside a ring, drawn in its paint color. */
    private class GlyphDrawable(private val letter: String, color: Int) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        override fun draw(canvas: Canvas) {
            val b = bounds
            val r = b.width() * 0.2f
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = b.width() * 0.035f
            canvas.drawCircle(b.exactCenterX(), b.exactCenterY(), r, paint)
            paint.style = Paint.Style.FILL
            paint.textSize = b.width() * 0.2f
            canvas.drawText(letter, b.exactCenterX(), b.exactCenterY() - (paint.descent() + paint.ascent()) / 2f, paint)
        }
        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    /** Full-color "legacy" icon: rounded square with the initial. */
    private class LegacyIcon(private val letter: String, private val color: Int) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun draw(canvas: Canvas) {
            val b = bounds
            paint.colorFilter = filter
            paint.alpha = a
            paint.color = color
            canvas.drawRoundRect(RectF(b), b.width() * 0.3f, b.width() * 0.3f, paint)
            paint.color = android.graphics.Color.WHITE
            paint.textSize = b.width() * 0.5f
            paint.typeface = Typeface.DEFAULT_BOLD
            paint.textAlign = Paint.Align.CENTER
            canvas.drawText(letter, b.exactCenterX(), b.exactCenterY() - (paint.descent() + paint.ascent()) / 2f, paint)
        }
        private var filter: ColorFilter? = null
        private var a = 255
        override fun setAlpha(alpha: Int) { a = alpha }
        override fun setColorFilter(colorFilter: ColorFilter?) { filter = colorFilter }
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    /** Runs the production [IconRenderer] on fake app icons. */
    private val loadIcon: suspend (AppEntry, Int) -> ImageBitmap? = { app, size ->
        val color = palette[Math.floorMod(app.label.hashCode(), palette.size)]
        val letter = app.label.take(1)
        // Layoutlib can't construct AdaptiveIconDrawable, so hand the monochrome layer over
        // directly; the drawing itself is the production code.
        val glyph = if (app.label in noMonochrome) null else GlyphDrawable(letter, android.graphics.Color.BLACK)
        IconRenderer.render(glyph, LegacyIcon(letter, color), size).asImageBitmap()
    }

    private val noActions = object : LauncherActions {
        override fun launch(app: AppEntry) {}
        override fun openAppInfo(app: AppEntry) {}
        override fun uninstall(app: AppEntry) {}
        override fun webSearch(query: String) {}
        override fun openClock() {}
        override fun requestUnlockHidden() {}
    }
    private val noEdits = object : LauncherEdits {
        override fun toggleFavorite(app: AppEntry) {}
        override fun moveFavorite(app: AppEntry, delta: Int) {}
        override fun setHidden(app: AppEntry, hidden: Boolean) {}
        override fun lockHidden() {}
    }

    private fun shot(
        state: UiState,
        query: String = "",
        listState: () -> LazyListState = { LazyListState() },
        activeLetter: String? = null,
    ) {
        paparazzi.snapshot {
            CascadeTheme {
                LauncherContent(
                        state = state,
                        query = query,
                        onQueryChange = {},
                        loadIcon = loadIcon,
                        actions = noActions,
                        edits = noEdits,
                        listState = listState(),
                        initialActiveLetter = activeLetter,
                    )
            }
        }
    }

    @Test
    fun home() = shot(baseState)

    @Test
    fun alphabetRail() {
        // Row index of the first "S" app: clock + favorites + header + apps before "S".
        val index = 1 + favorites.size + 1 + all.indexOfFirst { it.letter == "S" }
        shot(baseState, listState = { LazyListState(firstVisibleItemIndex = index - 3) }, activeLetter = "S")
    }

    @Test
    fun search() {
        val q = "ma"
        val results = listOf("Maps", "Gmail").map { byLabel.getValue(it) }
        shot(baseState.copy(results = results), query = q)
    }

    @Test
    fun hiddenUnlocked() {
        val state = baseState.copy(hiddenUnlocked = true, hiddenApps = hidden)
        shot(state, listState = { LazyListState(firstVisibleItemIndex = 1 + favorites.size + 1 + all.size - 8) })
    }
}
