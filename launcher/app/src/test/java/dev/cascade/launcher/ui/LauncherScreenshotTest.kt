package dev.cascade.launcher.ui

import android.content.ComponentName
import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Process
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import dev.cascade.launcher.HomeItem
import dev.cascade.launcher.UiState
import dev.cascade.launcher.data.AppEntry
import dev.cascade.launcher.data.AppTheme
import dev.cascade.launcher.data.BUILT_IN_LOOKS
import dev.cascade.launcher.data.DigestData
import dev.cascade.launcher.data.DigestItem
import dev.cascade.launcher.data.FocusPreset
import dev.cascade.launcher.data.FocusSession
import dev.cascade.launcher.data.Folder
import dev.cascade.launcher.data.Goal
import dev.cascade.launcher.data.Habit
import dev.cascade.launcher.data.IconRenderer
import dev.cascade.launcher.data.IconStyle
import dev.cascade.launcher.data.LauncherSettings
import dev.cascade.launcher.data.NotificationMode
import dev.cascade.launcher.data.Scene
import dev.cascade.launcher.data.TextSize
import dev.cascade.launcher.data.WidgetSlot
import dev.cascade.launcher.data.withLook
import dev.cascade.launcher.scene.STILL_TIME
import org.junit.Assume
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
        homeItems = favorites.map { HomeItem.App(it) },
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
    private val loadIcon: IconLoader = loader@{ app, size, look ->
        if (look.style == IconStyle.NONE) return@loader null
        val color = palette[Math.floorMod(app.label.hashCode(), palette.size)]
        val letter = app.label.take(1)
        // Layoutlib can't construct AdaptiveIconDrawable, so hand the monochrome layer over
        // directly; the drawing itself is the production code.
        val glyph = if (app.label in noMonochrome) null else GlyphDrawable(letter, android.graphics.Color.BLACK)
        IconRenderer.render(realistic[app.label] ?: LegacyIcon(letter, color), glyph.takeIf { app.label !in realistic }, null, null, look, size, app.customIcon).asImageBitmap()
    }

    /** Icons built like those of well-known apps: no themed layer, all kinds of backgrounds. */
    private class Art(val paint: (Canvas, Float) -> Unit) : Drawable() {
        override fun draw(canvas: Canvas) = paint(canvas, bounds.width().toFloat())
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(colorFilter: ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    private fun p(color: Long, stroke: Float = 0f) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color.toInt()
        if (stroke > 0f) { style = Paint.Style.STROKE; strokeWidth = stroke; strokeCap = Paint.Cap.ROUND }
    }

    private fun plate(c: Canvas, s: Float, paint: Paint) = c.drawRoundRect(RectF(0f, 0f, s, s), s * 0.22f, s * 0.22f, paint)

    private val realistic: Map<String, Drawable> = mapOf(
        // White symbol on one colour.
        "Phone" to Art { c, s ->
            plate(c, s, p(0xFF25D366))
            c.drawArc(RectF(s * 0.26f, s * 0.26f, s * 0.74f, s * 0.74f), 100f, 250f, false, p(0xFFFFFFFF, s * 0.09f))
            c.drawCircle(s * 0.5f, s * 0.5f, s * 0.09f, p(0xFFFFFFFF))
        },
        // White symbol on a strong gradient.
        "Camera" to Art { c, s ->
            plate(c, s, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = android.graphics.LinearGradient(0f, s, s, 0f, intArrayOf(0xFFFEDA75.toInt(), 0xFFD62976.toInt(), 0xFF4F5BD5.toInt()), null, android.graphics.Shader.TileMode.CLAMP) })
            c.drawRoundRect(RectF(s * 0.24f, s * 0.24f, s * 0.76f, s * 0.76f), s * 0.15f, s * 0.15f, p(0xFFFFFFFF, s * 0.065f))
            c.drawCircle(s * 0.5f, s * 0.5f, s * 0.13f, p(0xFFFFFFFF, s * 0.065f))
        },
        // Several colours on white.
        "Maps" to Art { c, s ->
            plate(c, s, p(0xFFFFFFFF))
            val r = RectF(s * 0.24f, s * 0.24f, s * 0.76f, s * 0.76f)
            listOf(0xFFEA4335, 0xFFFBBC05, 0xFF34A853, 0xFF4285F4).forEachIndexed { i, col -> c.drawArc(r, -90f + i * 90f, 90f, false, Paint(p(col, s * 0.13f)).apply { strokeCap = Paint.Cap.BUTT }) }
        },
        // Round, free-standing, dark lines on colour.
        "Spotify" to Art { c, s ->
            c.drawCircle(s / 2, s / 2, s * 0.48f, p(0xFF1ED760))
            for (i in 0..2) c.drawArc(RectF(s * (0.20f + i * 0.05f), s * (0.30f + i * 0.13f), s * (0.80f - i * 0.05f), s * (0.72f + i * 0.13f)), -145f, 110f, false, p(0xFF121212, s * (0.075f - i * 0.012f)))
        },
        // A colour on black.
        "Banking" to Art { c, s ->
            plate(c, s, p(0xFF0A0A0A))
            c.drawRect(s * 0.30f, s * 0.22f, s * 0.42f, s * 0.78f, p(0xFFE50914)); c.drawRect(s * 0.58f, s * 0.22f, s * 0.70f, s * 0.78f, p(0xFFE50914))
            c.drawPath(android.graphics.Path().apply { moveTo(s * 0.30f, s * 0.22f); lineTo(s * 0.42f, s * 0.22f); lineTo(s * 0.70f, s * 0.78f); lineTo(s * 0.58f, s * 0.78f); close() }, p(0xFFFF2A2A))
        },
        // A logo without any background.
        "Messages" to Art { c, s ->
            c.drawPath(android.graphics.Path().apply { moveTo(s * 0.08f, s * 0.48f); lineTo(s * 0.92f, s * 0.12f); lineTo(s * 0.78f, s * 0.86f); lineTo(s * 0.46f, s * 0.64f); lineTo(s * 0.36f, s * 0.82f); lineTo(s * 0.32f, s * 0.58f); close() }, p(0xFF2AABEE))
            c.drawPath(android.graphics.Path().apply { moveTo(s * 0.32f, s * 0.58f); lineTo(s * 0.80f, s * 0.24f); lineTo(s * 0.46f, s * 0.64f); close() }, p(0xFFFFFFFF))
        },
        // A picture: no symbol to find.
        "Gallery" to Art { c, s ->
            c.save(); c.clipPath(IconRenderer.shapePath(dev.cascade.launcher.data.IconShape.ROUNDED, s))
            val r = java.util.Random(4)
            for (y in 0..5) for (x in 0..5) c.drawRect(x * s / 6, y * s / 6, (x + 1) * s / 6, (y + 1) * s / 6, p(0xFF000000 or (r.nextInt(0xFFFFFF).toLong())))
            c.restore()
        },
    )

    private val noActions = object : LauncherActions {
        override fun launch(app: AppEntry) {}
        override fun launchPackage(packageName: String) {}
        override fun openNotification(packageName: String, key: String) = false
        override fun openAppInfo(app: AppEntry) {}
        override fun uninstall(app: AppEntry) {}
        override fun webSearch(query: String) {}
        override fun openClock() {}
        override fun requestUnlockHidden() {}
        override fun openNotificationAccess() {}
        override fun requestPostNotifications() {}
        override fun openAppNotificationSettings(packageName: String) {}
        override fun pickDigestTime() {}
        override fun setLiveWallpaper() {}
        override fun openUsageAccess() {}
        override fun saveBackup(password: String) {}
        override fun loadBackup(password: String) {}
        override fun requestDefaultHome() {}
        override fun openNotificationShade() {}
        override suspend fun shortcuts(app: AppEntry) = emptyList<dev.cascade.launcher.data.AppShortcut>()
        override fun launchShortcut(app: AppEntry, shortcut: dev.cascade.launcher.data.AppShortcut) {}
    }
    private val noEdits = object : LauncherEdits {
        override fun toggleFavorite(app: AppEntry) {}
        override fun moveHomeItem(key: String, delta: Int) {}
        override fun saveFolder(id: String?, name: String, apps: List<String>) {}
        override fun addToFolder(id: String, appKey: String) {}
        override fun deleteFolder(id: String) {}
        override fun setRailLeft(left: Boolean) {}
        override fun setSceneAccent(on: Boolean) {}
        override fun setHidden(app: AppEntry, hidden: Boolean) {}
        override fun lockHidden() {}
        override fun moveWidget(id: Int, delta: Int) {}
        override fun setWidgetHeight(id: Int, heightDp: Int) {}
        override fun setNotificationMode(packageName: String, mode: NotificationMode) {}
        override fun removeDigestTime(minuteOfDay: Int) {}
        override fun clearDigest() {}
        override fun dismissDigestItems(ids: Set<Long>) {}
        override fun dismissDigestApp(packageName: String) {}
        override fun deliverDigestNow() {}
        override fun startFocus(minutes: Int) {}
        override fun stopFocus() {}
        override fun change(transform: (LauncherSettings) -> LauncherSettings) {}
        override fun setScene(scene: Scene) {}
        override fun setAnimateScene(animate: Boolean) {}
        override fun addGoal(text: String, frog: Boolean) {}
        override fun toggleGoal(index: Int) {}
        override fun removeGoal(index: Int) {}
        override fun editGoal(index: Int, text: String) {}
        override fun makeFrog(index: Int) {}
        override fun postponeGoal(index: Int) {}
        override fun restoreGoal(index: Int, goal: Goal) {}
        override fun editInbox(index: Int, text: String) {}
        override fun restoreInbox(index: Int, text: String) {}
        override fun addHabit(name: String) {}
        override fun toggleHabit(id: String) {}
        override fun removeHabit(id: String) {}
        override fun restoreHabit(index: Int, habit: Habit) {}
        override fun setSceneDaylight(on: Boolean) {}
        override fun setNotificationDots(on: Boolean) {}
        override fun setShowGoals(show: Boolean) {}
        override fun toggleMindful(packageName: String) {}
        override fun recordResisted() {}
        override fun setUsageLimit(packageName: String, minutes: Int) {}
        override fun addExtraMinutes(packageName: String, minutes: Int) {}
        override fun startFocusSession(task: String, preset: FocusPreset?) {}
        override fun pauseFocusSession() {}
        override fun resumeFocusSession() {}
        override fun stopFocusSession() {}
        override fun setFocusPreset(preset: FocusPreset) {}
        override fun setFocusRounds(rounds: Int) {}
        override fun setScreenGoal(minutes: Int) {}
        override fun setWindDown(start: Int, end: Int) {}
        override fun setEveningReview(on: Boolean) {}
        override fun captureTask(text: String) {}
        override fun addToInbox(text: String) {}
        override fun removeInbox(index: Int) {}
        override fun promoteInbox(index: Int, frog: Boolean) {}
        override fun addPlan(text: String, frog: Boolean) {}
        override fun removePlan(index: Int) {}
        override fun carryOverUndone() {}
    }

    /** Stand-ins for other apps' widgets (layoutlib can't host real ones). */
    private val fakeWidgetText = mapOf(
        1 to ("Tasks — today" to "☐  Finish launcher settings\n☐  Read 20 pages\n☑  Morning run\n☐  Call the bank"),
        2 to ("Notes" to "12 notes left to review\nLast edited: Shopping list"),
        4 to ("ForestTask — Frog & important" to "🐸  Write thesis chapter 2\n★  Prepare exam notes\n★  Pay rent\n\n3 tasks · 1 frog"),
        3 to ("Calendar — November" to (1..30).joinToString("\n") { d -> "Dec ${d.toString().padStart(2)}   ${8 + d % 9}:00  " + listOf("Team call", "Dentist", "Focus block", "Gym", "Lunch with Anna", "Study session")[d % 6] }),
    )
    private val fakeWidgets = object : WidgetController {
        override fun providers() = emptyList<WidgetProviderEntry>()
        override fun add(entry: WidgetProviderEntry, slot: WidgetSlot) {}
        override fun remove(id: Int) {}
        override fun label(id: Int) = fakeWidgetText[id]?.first
        override fun defaultHeightDp(id: Int) = if (id == 2) 110 else 190
        override fun resize(id: Int, widthDp: Int, heightDp: Int) {}
        override fun canConfigure(id: Int) = id == 4
        override fun configure(id: Int) {}
        override fun createView(context: Context, id: Int): View {
            val (title, body) = fakeWidgetText.getValue(id)
            return LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(48, 40, 48, 40)
                addView(TextView(context).apply { text = title; setTextColor(android.graphics.Color.WHITE); textSize = 17f })
                addView(TextView(context).apply { text = body; setTextColor(0xFFB0B4B8.toInt()); textSize = 14f; setPadding(0, 16, 0, 0); setLineSpacing(10f, 1f) })
            }
        }
    }

    private fun shot(
        state: UiState,
        page: Int = Pages.HOME,
        query: String = "",
        overlay: Overlay? = null,
        listState: () -> LazyListState = { LazyListState() },
        activeLetter: String? = null,
        wallpaper: Boolean = false,
        sceneTime: Float? = STILL_TIME,
        name: String? = null,
        clock: Long = FIXED_NOW,
    ) {
        paparazzi.snapshot(name) {
            // Stand-in for the phone's wallpaper (only visible with the Wallpaper theme).
            androidx.compose.foundation.layout.Box(
                androidx.compose.ui.Modifier.fillMaxSize().background(
                    if (wallpaper) Brush.linearGradient(listOf(Color(0xFF1F3B57), Color(0xFF3D2C5E), Color(0xFF7A3E5C), Color(0xFFC0705A)))
                    else Brush.linearGradient(listOf(Color.Black, Color.Black)),
                ),
            ) {
                androidx.compose.runtime.CompositionLocalProvider(LocalClock provides { clock }, LocalStill provides true) {
                LauncherContent(
                    state = state,
                    query = query,
                    onQueryChange = {},
                    loadIcon = loadIcon,
                    actions = noActions,
                    edits = noEdits,
                    widgets = fakeWidgets,
                    pagerState = rememberPagerState(initialPage = page) { Pages.COUNT },
                    overlay = overlay,
                    onOverlayChange = {},
                    battery = BatteryInfo(84, charging = true),
                    allAppsListState = listState(),
                    initialActiveLetter = activeLetter,
                    sceneTime = sceneTime,
                )
                }
            }
        }
    }

    private val now = FIXED_NOW
    private var nextId = 0L
    private fun n(pkg: String, app: String, title: String, text: String, minutesAgo: Int) =
        DigestItem(nextId++, pkg, app, title, text, now - minutesAgo * 60_000L)
    private fun m(pkg: String, app: String, chat: String, who: String, text: String, minutesAgo: Int) =
        DigestItem(nextId++, pkg, app, who, text, now - minutesAgo * 60_000L, key = chat, chat = chat)
    private val chatApp = "com.example.messages"
    private val digest = DigestData(
        delivered = listOf(
            m(chatApp, "Messages", "Anna", "Anna", "Are we still on for tonight?", 5),
            m(chatApp, "Messages", "Family", "Dad", "Photos from Sunday", 12),
            m(chatApp, "Messages", "Anna", "Anna", "I can bring the cake", 20),
            m(chatApp, "Messages", "Work group", "Leo", "Meeting moved to 3 pm", 34),
            m(chatApp, "Messages", "Leo", "Leo", "Did you see the match?", 41),
            m(chatApp, "Messages", "Family", "Mum", "Call me when you can", 55),
            n("com.instagram", "Instagram", "New follower", "lena.k started following you", 25),
            n("com.instagram", "Instagram", "Story", "3 friends posted stories", 50),
            n("com.example.news", "News", "Morning briefing", "5 stories you might like", 70),
        ),
        pending = listOf(n("com.example.news", "News", "Breaking", "Something happened", 2), n("com.instagram", "Instagram", "Like", "x liked your photo", 3)),
        deliveredAt = now,
    )
    private val fullState = baseState.copy(
        settings = LauncherSettings(
            widgets = listOf(1, 2),
            quickWidget = 3,
            notificationModes = mapOf(
                "com.example.spotify" to NotificationMode.BLOCK,
                "com.example.news" to NotificationMode.SUMMARY,
                "com.example.gmail" to NotificationMode.SUMMARY,
            ),
            digestTimes = listOf(12 * 60 + 30, 19 * 60),
        ),
        digest = digest,
        notificationAccess = true,
    )

    @Test
    fun home() = shot(fullState)

    @Test
    fun widgetsPage() = shot(fullState, page = Pages.WIDGETS)

    @Test
    fun quickWidget() = shot(fullState, overlay = Overlay.QuickWidget)

    @Test
    fun allApps() = shot(fullState, page = Pages.ALL_APPS)

    @Test
    fun alphabetRail() {
        // Row index of the first "S" app: header + apps before "S".
        val index = 1 + all.indexOfFirst { it.letter == "S" }
        shot(fullState, page = Pages.ALL_APPS, listState = { LazyListState(firstVisibleItemIndex = index - 3) }, activeLetter = "S")
    }

    @Test
    fun search() {
        shot(fullState, page = Pages.ALL_APPS, query = "ma")
    }

    @Test
    fun settings() = shot(fullState, overlay = Overlay.Settings())

    @Test
    fun summary() = shot(fullState, overlay = Overlay.Digest)

    @Test
    fun summaryEmpty() = shot(fullState.copy(digest = DigestData()), overlay = Overlay.Digest)

    @Test
    fun summaryCardOnScene() = shot(fullState.copy(settings = fullState.settings.copy(scene = Scene.CABIN, showGoals = false)))

    @Test
    fun summaryCardOff() = shot(fullState.copy(settings = fullState.settings.copy(digestCard = false)))

    @Test
    fun summarySetup() = shot(fullState.copy(summarySuggestions = all.take(6)), overlay = Overlay.Settings(SettingsPage.NOTIFICATIONS))

    @Test
    fun focusActive() = shot(fullState.copy(settings = fullState.settings.copy(focusUntil = now + 90 * 60_000L)))

    @Test
    fun appearanceSettings() = shot(fullState.copy(settings = fullState.settings.copy(theme = AppTheme.MIDNIGHT)), overlay = Overlay.Settings(SettingsPage.APPEARANCE))

    @Test
    fun themeGraphite() = shot(fullState.copy(settings = fullState.settings.copy(theme = AppTheme.GRAPHITE)))

    @Test
    fun themeMidnight() = shot(fullState.copy(settings = fullState.settings.copy(theme = AppTheme.MIDNIGHT)))

    @Test
    fun themeForest() = shot(fullState.copy(settings = fullState.settings.copy(theme = AppTheme.FOREST, iconStyle = IconStyle.NONE, textSize = TextSize.LARGE)))

    @Test
    fun themeSand() = shot(fullState.copy(settings = fullState.settings.copy(theme = AppTheme.SAND)))

    @Test
    fun themeWallpaper() = shot(fullState.copy(settings = fullState.settings.copy(theme = AppTheme.WALLPAPER, iconStyle = IconStyle.COLOR)), wallpaper = true)

    // ---- 1.4: scenes, Today goals, mindful pause -------------------------------------

    private val today = java.time.Instant.ofEpochMilli(FIXED_NOW).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString()
    private val goals = listOf(Goal("Finish the tax report", frog = true), Goal("30 min reading", done = true), Goal("Call Mum"))

    private fun sceneState(scene: Scene, withGoals: Boolean = true) = fullState.copy(
        settings = fullState.settings.copy(
            scene = scene,
            theme = AppTheme.AMOLED,
            goals = if (withGoals) goals else emptyList(),
            goalsDate = today,
        ),
    )

    @Test
    fun sceneForest() = shot(sceneState(Scene.FOREST))

    @Test
    fun sceneNight() = shot(sceneState(Scene.NIGHT, withGoals = false))

    @Test
    fun sceneOcean() = shot(sceneState(Scene.OCEAN))

    @Test
    fun sceneAurora() = shot(sceneState(Scene.AURORA, withGoals = false))

    @Test
    fun sceneForestAllApps() = shot(sceneState(Scene.FOREST), page = Pages.ALL_APPS)

    @Test
    fun todayAllDone() = shot(
        fullState.copy(settings = fullState.settings.copy(goals = goals.map { it.copy(done = true) }, goalsDate = today)),
    )

    @Test
    fun todayFrogDone() = shot(
        fullState.copy(settings = fullState.settings.copy(goals = listOf(Goal("Finish the tax report", done = true, frog = true), Goal("Call Mum")), goalsDate = today)),
    )

    @Test
    fun todayEmpty() = shot(fullState.copy(settings = fullState.settings.copy(scene = Scene.FOREST)))

    @Test
    fun todayWidget() = shot(sceneState(Scene.FOREST).let { it.copy(settings = it.settings.copy(todayWidget = 4)) })

    // ---- 1.6: screen time and limits --------------------------------------------------

    private fun usageState(): UiState {
        val pkgs = fullState.apps.map { it.component.packageName }
        val minutes = listOf(74, 46, 31, 22, 12, 8, 3)
        val usage = pkgs.zip(minutes).associate { (p, m) -> p to m * 60_000L }
        return sceneState(Scene.FOREST).let {
            it.copy(
                usageAccess = true,
                usage = usage,
                usageOpens = pkgs.zip(listOf(23, 4, 9, 2, 6, 5, 1)).toMap(),
                usageWeek = listOf(250, 212, 305, 0, 188, 164, 196).map { it * 60_000L },
                settings = it.settings.copy(usageLimits = mapOf(pkgs[0] to 60, pkgs[1] to 50, pkgs[2] to 30)),
            )
        }
    }

    @Test
    fun usageScreen() = shot(usageState(), overlay = Overlay.Usage(focus = usageState().apps[1].component.packageName))

    @Test
    fun usageHome() = shot(usageState())

    @Test
    fun usageAllApps() = shot(usageState(), page = Pages.ALL_APPS)

    @Test
    fun usageNoAccess() = shot(fullState, overlay = Overlay.Usage())

    @Test
    fun limitReached() = shot(usageState(), overlay = Overlay.LimitReached(usageState().apps[0]))

    // ---- 2.0: folders, wave rail, more scenes, settings pages ---------------------------

    private val social = Folder("f1", "Social", listOf("Signal", "Slack", "Teams", "YouTube", "Music").mapNotNull { byLabel[it]?.key })

    private fun folderState(scene: Scene = Scene.FOREST): UiState {
        val folderApps = social.apps.mapNotNull { k -> all.firstOrNull { it.key == k } }
        val base = sceneState(scene, withGoals = false)
        return base.copy(
            homeItems = listOf(HomeItem.App(favorites[0]), HomeItem.FolderItem(social, folderApps)) + favorites.drop(1).map { HomeItem.App(it) },
            settings = base.settings.copy(folders = listOf(social), showGoals = false),
        )
    }

    @Test
    fun folderHome() = shot(folderState())

    @Test
    fun folderOpen() = shot(folderState(), overlay = Overlay.Folder("f1"))

    @Test
    fun folderEdit() = shot(folderState(), overlay = Overlay.FolderEdit("f1"))

    @Test
    fun railLeft() {
        val state = fullState.copy(settings = fullState.settings.copy(railLeft = true))
        shot(state, page = Pages.ALL_APPS, activeLetter = "G")
    }

    @Test
    fun sceneSnow() = shot(folderState(Scene.SNOW))

    @Test
    fun sceneSakura() = shot(folderState(Scene.SAKURA))

    @Test
    fun sceneDesert() = shot(folderState(Scene.DESERT))

    @Test
    fun sceneCity() = shot(folderState(Scene.CITY))

    @Test
    fun sceneNebula() = shot(folderState(Scene.NEBULA))

    @Test
    fun mindfulPause() = shot(
        sceneState(Scene.FOREST).let { it.copy(settings = it.settings.copy(resistedCount = 3, resistedDate = today)) },
        overlay = Overlay.Mindful(app("Instagram")),
    )

    @Test
    fun backgroundSettings() = shot(sceneState(Scene.FOREST), overlay = Overlay.Settings(SettingsPage.BACKGROUND))

    /**
     * Preview frames of each scene for an animated GIF (not part of the normal run):
     * CASCADE_FRAMES=1 ./gradlew recordPaparazziDebug --tests '*sceneFrames'
     */
    @Test
    fun sceneFrames() {
        Assume.assumeTrue(System.getenv("CASCADE_FRAMES") != null)
        for (scene in Scene.entries.filter { it != Scene.NONE }) {
            for (i in 0 until FRAMES) {
                shot(sceneState(scene), sceneTime = STILL_TIME + i / 12f, name = "frame_${scene.name.lowercase()}_${i.toString().padStart(3, '0')}")
            }
        }
    }

    // 3.0 visuals
    @Test
    fun sceneAutumn() = shot(sceneState(Scene.AUTUMN))

    @Test
    fun sceneLavender() = shot(folderState(Scene.LAVENDER))

    @Test
    fun sceneUnderwater() = shot(sceneState(Scene.UNDERWATER, withGoals = false))

    @Test
    fun homeSand() = shot(
        fullState.copy(settings = fullState.settings.copy(theme = AppTheme.SAND, goals = goals, goalsDate = today)),
    )

    @Test
    fun homeAccentOff() = shot(sceneState(Scene.LAVENDER).let { it.copy(settings = it.settings.copy(sceneAccent = false)) })

    /** The long-press menu lives in a popup window Paparazzi can't capture; this shows its content. */
    @Test
    fun glassMenu() {
        paparazzi.snapshot {
            CascadeTheme(scene = Scene.FOREST) {
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
                    dev.cascade.launcher.scene.SceneBackground(Scene.FOREST, animate = false, parallax = { 0f }, fixedTime = STILL_TIME)
                    androidx.compose.foundation.layout.Column(
                        androidx.compose.ui.Modifier
                            .padding(start = 40.dp, top = 220.dp)
                            .width(250.dp)
                            .glass(androidx.compose.foundation.shape.RoundedCornerShape(22.dp), strong = true, elevation = 16.dp)
                            .padding(vertical = 8.dp),
                    ) {
                        GlassMenuItem("Remove from favorites", androidx.compose.material.icons.Icons.Default.FavoriteBorder) {}
                        GlassMenuItem("Move up", androidx.compose.material.icons.Icons.Default.KeyboardArrowUp) {}
                        GlassMenuItem("New folder with this app…", androidx.compose.material.icons.Icons.Default.Add) {}
                        GlassMenuItem("Pause before opening", androidx.compose.material.icons.Icons.Default.Face) {}
                        GlassMenuItem("Set daily limit…", androidx.compose.material.icons.Icons.Default.DateRange) {}
                        GlassMenuItem("Hide", androidx.compose.material.icons.Icons.Default.Lock) {}
                        GlassMenuItem("App info", androidx.compose.material.icons.Icons.Default.Info) {}
                        GlassMenuItem("Uninstall", androidx.compose.material.icons.Icons.Default.Delete, danger = true) {}
                    }
                }
            }
        }
    }

    @Test
    fun appearanceAccent() = shot(sceneState(Scene.AUTUMN), overlay = Overlay.Settings(SettingsPage.BACKGROUND))

    // 3.0 productivity

    private fun at(hour: Int, minute: Int): Long = java.time.LocalDateTime.of(2026, 12, 8, hour, minute)
        .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** Screen time, goals half done, a frog streak and some focus already today. */
    private fun productiveState(): UiState = usageState().let {
        it.copy(
            settings = it.settings.copy(
                frogDays = setOf("2026-12-05", "2026-12-06", "2026-12-07"),
                screenGoal = 240,
                inbox = listOf("Book dentist", "Gift for Leo"),
                focusLog = mapOf(today to 50),
                focusRoundsLog = mapOf(today to 2),
                resistedCount = 4,
                resistedDate = today,
            ),
        )
    }

    @Test
    fun focusRingHome() = shot(
        productiveState().let {
            it.copy(
                settings = it.settings.copy(
                    focusSession = FocusSession(FIXED_NOW - (37 * 60_000L + 30_000L), 25, 5, 4, "Finish the tax report"),
                ),
            )
        },
    )

    @Test
    fun focusBreakPaused() = shot(
        productiveState().let {
            it.copy(
                settings = it.settings.copy(
                    focusSession = FocusSession(FIXED_NOW - 27 * 60_000L, 25, 5, 4, "", pausedAt = FIXED_NOW - 60_000L),
                    screenGoal = 150,
                ),
            )
        },
    )

    @Test
    fun focusBlock() = shot(
        productiveState().let {
            it.copy(settings = it.settings.copy(focusSession = FocusSession(FIXED_NOW - 12 * 60_000L, 25, 5, 4, "Finish the tax report")))
        },
        overlay = Overlay.FocusBlock(app("Instagram")),
    )

    @Test
    fun eveningHome() = shot(productiveState(), clock = at(19, 40))

    @Test
    fun eveningReview() = shot(
        productiveState().let {
            it.copy(
                settings = it.settings.copy(
                    goals = listOf(Goal("Finish the tax report", done = true, frog = true), Goal("30 min reading", done = true), Goal("Call Mum")),
                    frogDays = it.settings.frogDays + today,
                    plan = listOf(Goal("Write chapter 2", frog = true)),
                    planDate = "2026-12-09",
                ),
            )
        },
        overlay = Overlay.Review,
        clock = at(21, 10),
    )

    @Test
    fun searchCapture() = shot(fullState, page = Pages.ALL_APPS, query = "buy birthday gift for Leo")

    // 5.0: looks, icon theme, typefaces, clocks, set-up

    private fun lookState(id: String) = productiveState().let { it.copy(settings = it.settings.copy(showGoals = false).withLook(BUILT_IN_LOOKS.first { l -> l.id == id })) }

    @Test fun lookCabin() = shot(lookState("cabin"))
    @Test fun lookCampfire() = shot(lookState("campfire"))
    @Test fun lookRain() = shot(folderState(Scene.WINDOW).let { it.copy(settings = it.settings.withLook(BUILT_IN_LOOKS.first { l -> l.id == "rain" })) })
    @Test fun lookLanterns() = shot(lookState("lanterns"))
    @Test fun lookForest() = shot(lookState("forest"))
    @Test fun lookBlossom() = shot(lookState("blossom"))
    @Test fun lookAurora() = shot(lookState("aurora"))
    @Test fun lookSpace() = shot(lookState("space"))
    @Test fun lookPure() = shot(lookState("pure"))
    @Test fun lookPaper() = shot(lookState("paper"))

    @Test fun looksSettings() = shot(lookState("cabin"), overlay = Overlay.Settings(SettingsPage.LOOKS))
    @Test fun looksSettingsMixed() = shot(
        lookState("space").let { it.copy(settings = it.settings.copy(font = dev.cascade.launcher.data.FontStyle.HAND, ownLooks = listOf(BUILT_IN_LOOKS[0].copy(id = "own-1", name = "Mein Look", icons = IconStyle.COLOR)))) },
        overlay = Overlay.Settings(SettingsPage.LOOKS),
    )
    @Test fun setupWindow() = shot(lookState("rain").copy(isDefaultHome = false, wallpaperActive = false), overlay = Overlay.Setup)
    @Test fun setupOnHome() = shot(lookState("cabin").copy(isDefaultHome = false, wallpaperActive = false))
    @Test fun customizeApp() = shot(
        lookState("lanterns").let { s -> s.copy(apps = s.apps.map { if (it.label == "Notes") it.customized("Ideen", "🌿") else it }) },
        overlay = Overlay.AppEdit(byLabel.getValue("Notes").key),
    )

    /** Every style (rows) on icons built like those of real apps, plus an own emoji. */
    @Test
    fun iconStyles() {
        paparazzi.snapshot {
            val styles = IconStyle.entries.filter { it != IconStyle.NONE }
            androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.fillMaxSize().background(Color(0xFF25305A))) {
                styles.forEachIndexed { i, style ->
                    androidx.compose.foundation.layout.Row {
                        (realistic.keys.map { it to null } + ("Phone" to "🌿")).forEach { (name, emoji) ->
                            val look = dev.cascade.launcher.data.IconLook(style, dev.cascade.launcher.data.IconShape.entries[i % 5], android.graphics.Color.WHITE, 0xFFFFD08A.toInt())
                            val bmp = IconRenderer.render(realistic.getValue(name), null, null, null, look, 110, emoji)
                            androidx.compose.foundation.Image(bmp.asImageBitmap(), null, androidx.compose.ui.Modifier.padding(5.dp).size(41.dp))
                        }
                    }
                }
            }
        }
    }

    // 4.0: tasks window, routines, cosy scenes, dots

    private fun tasksState(scene: Scene = Scene.CABIN): UiState = productiveState().let {
        it.copy(
            dots = setOf("com.example.messages"),
            settings = it.settings.copy(
                scene = scene,
                inbox = listOf("Book dentist", "Gift for Leo", "Read the climbing article"),
                taskLog = mapOf("2026-12-03" to 2, "2026-12-04" to 3, "2026-12-05" to 1, "2026-12-07" to 3, today to 1),
                habits = listOf(
                    Habit("a", "💧 Drink water", setOf(today, "2026-12-07", "2026-12-06", "2026-12-05")),
                    Habit("b", "📖 10 pages", setOf("2026-12-07", "2026-12-06", "2026-12-04")),
                    Habit("c", "Guitar", setOf("2026-12-03")),
                ),
            ),
        )
    }

    @Test
    fun tasks() = shot(tasksState(), overlay = Overlay.Tasks())

    @Test
    fun tasksEmpty() = shot(sceneState(Scene.CAMPFIRE, withGoals = false), overlay = Overlay.Tasks())

    @Test
    fun tasksSand() = shot(tasksState(Scene.NONE).let { it.copy(settings = it.settings.copy(theme = AppTheme.SAND)) }, overlay = Overlay.Tasks())

    @Test
    fun sceneCabin() = shot(tasksState())

    @Test
    fun sceneCampfire() = shot(sceneState(Scene.CAMPFIRE, withGoals = false))

    @Test
    fun sceneWindow() = shot(folderState(Scene.WINDOW))

    @Test
    fun sceneLanterns() = shot(folderState(Scene.LANTERNS))

    // 5.3: scenes made with Blender
    @Test
    fun sceneLake() = shot(folderState(Scene.LAKE))

    @Test
    fun sceneVillage() = shot(sceneState(Scene.VILLAGE))

    @Test
    fun sceneMagic() = shot(folderState(Scene.MAGIC))

    @Test
    fun background3dSettings() = shot(sceneState(Scene.LAKE), overlay = Overlay.Settings(SettingsPage.BACKGROUND))

    /** Midnight: the light over the scene is darker and bluer. */
    @Test
    fun sceneCabinNight() = shot(tasksState(), clock = at(23, 50))

    @Test
    fun notificationSettings() = shot(fullState, overlay = Overlay.Settings(SettingsPage.NOTIFICATIONS))

    @Test
    fun widgetSettings() = shot(fullState, overlay = Overlay.Settings(SettingsPage.WIDGETS))

    @Test
    fun windDownHome() = shot(
        productiveState().let { it.copy(settings = it.settings.copy(windDownStart = 22 * 60 + 30, windDownEnd = 6 * 60, scene = Scene.NIGHT, goals = emptyList())) },
        clock = at(22, 45),
    )

    @Test
    fun productivitySettings() = shot(productiveState(), overlay = Overlay.Settings(SettingsPage.PRODUCTIVITY))

    // 3.1 measuring
    @Test
    fun aboutPage() = shot(fullState, overlay = Overlay.Settings(SettingsPage.ABOUT))

    @Test
    fun perfBadge() = paparazzi.snapshot {
        CascadeTheme(AppTheme.AMOLED, Scene.FOREST) {
            androidx.compose.foundation.layout.Column(
                androidx.compose.ui.Modifier.fillMaxSize().background(Color(0xFF14261F)),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(24.dp),
            ) {
                // Smooth, slightly late, clearly stuttering.
                PerfBadge(dev.cascade.launcher.perf.FrameSnapshot(600, 6, 0, 7, 11, 15, 17))
                PerfBadge(dev.cascade.launcher.perf.FrameSnapshot(600, 48, 4, 9, 18, 31, 60))
                PerfBadge(dev.cascade.launcher.perf.FrameSnapshot(600, 150, 25, 14, 40, 90, 210))
                PerfBadge(null)
            }
        }
    }

    private companion object {
        const val FRAMES = 48

        /** Tue 8 Dec 2026, 15:55 local time: same clock in every screenshot. */
        val FIXED_NOW: Long = java.time.LocalDateTime.of(2026, 12, 8, 15, 55)
            .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    }
}
