package dev.cascade.launcher.ui

import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Process
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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

    /** Rounded-square placeholder icon with the app's initial. */
    private val loadIcon: suspend (AppEntry, Int) -> ImageBitmap? = { app, size ->
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette[Math.floorMod(app.label.hashCode(), palette.size)] }
        c.drawRoundRect(RectF(0f, 0f, size.toFloat(), size.toFloat()), size * 0.3f, size * 0.3f, p)
        p.color = android.graphics.Color.WHITE
        p.textSize = size * 0.5f
        p.typeface = Typeface.DEFAULT_BOLD
        p.textAlign = Paint.Align.CENTER
        c.drawText(app.label.take(1), size / 2f, size / 2f - (p.descent() + p.ascent()) / 2f, p)
        bmp.asImageBitmap()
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

    /** Stand-in for the phone's wallpaper. */
    @Composable
    private fun Wallpaper(content: @Composable () -> Unit) {
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.linearGradient(
                        listOf(Color(0xFF1F3B57), Color(0xFF3D2C5E), Color(0xFF7A3E5C), Color(0xFFC0705A)),
                    ),
                ),
        ) { content() }
    }

    private fun shot(
        state: UiState,
        query: String = "",
        listState: () -> LazyListState = { LazyListState() },
        activeLetter: String? = null,
    ) {
        paparazzi.snapshot {
            CascadeTheme {
                Wallpaper {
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
