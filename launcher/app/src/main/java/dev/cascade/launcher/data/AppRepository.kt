package dev.cascade.launcher.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.Collator
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class AppEntry(
    /** Stable id: component + user serial (survives reboots, distinguishes work profile). */
    val key: String,
    val label: String,
    val component: ComponentName,
    val user: UserHandle,
    val isWorkProfile: Boolean,
    /** The user's own icon for this app: an emoji or [ICON_ORIGINAL]; null = follow the style. */
    val customIcon: String? = null,
    /** Different after every update of the app: rows then fetch the icon again. */
    val revision: String = "",
) {
    /** Lower-case, accent-free label used for matching. */
    val searchKey: String = normalize(label)

    /** The name as [searchApps] compares it, prepared once. */
    internal val names: List<SearchName> = searchNames(label)

    /** Section letter for the alphabet rail. */
    val letter: String = searchKey.firstOrNull()
        ?.takeIf { it.isLetter() }
        ?.uppercaseChar()
        ?.toString()
        ?: "#"

    override fun equals(other: Any?) = other is AppEntry && other.key == key && other.label == label &&
        other.customIcon == customIcon && other.revision == revision
    override fun hashCode() = key.hashCode()

    /** With the user's own name and icon; keeps the instance when nothing changes. */
    fun customized(name: String?, icon: String?): AppEntry =
        if ((name == null || name == label) && icon == customIcon) this
        else AppEntry(key, name ?: label, component, user, isWorkProfile, icon, revision)
}

private val MARKS = Regex("\\p{Mn}+")
fun normalize(s: String): String =
    Normalizer.normalize(s, Normalizer.Form.NFD).replace(MARKS, "").lowercase().replace("ß", "ss").trim()

/**
 * Reads launchable activities through [LauncherApps] (works for the main and work profile
 * and needs no QUERY_ALL_PACKAGES) and pushes a fresh list whenever apps change.
 */
class AppRepository(context: Context) {
    private val appContext = context.applicationContext
    private val launcherApps = appContext.getSystemService(LauncherApps::class.java)
    private val userManager = appContext.getSystemService(UserManager::class.java)
    // Two at a time: drawing a page of icons must not take every core from the scrolling.
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val iconThreads = Dispatchers.Default.limitedParallelism(2)
    private val infos = ConcurrentHashMap<String, LauncherActivityInfo>()
    private val disk = IconDiskCache(File(appContext.cacheDir, "icons"))

    // Sized by memory (1/8 of the app's heap, at most 48 MB) instead of a fixed count, so icons
    // at every size (rows, folders, tiles) stay cached while scrolling.
    private val iconCache = object : LruCache<String, ImageBitmap>(
        (Runtime.getRuntime().maxMemory() / 8 / 1024).coerceAtMost(48L * 1024).toInt(),
    ) {
        override fun sizeOf(key: String, value: ImageBitmap): Int =
            (value.asAndroidBitmap().allocationByteCount / 1024).coerceAtLeast(1)
    }

    private val revisions = ConcurrentHashMap<String, Int>()
    private val listCache = AppListCache(File(appContext.noBackupFilesDir, "apps.enc"))
    @Volatile private var latest: List<AppEntry>? = null

    /** The list of last time at once (if there is one), then the current one and every change. */
    fun apps(): Flow<List<AppEntry>> = flow {
        (latest ?: savedApps()?.also { latest = it })?.let { emit(it) }
        emitAll(freshApps())
    }.distinctUntilChanged().flowOn(Dispatchers.IO)

    private fun savedApps(): List<AppEntry>? {
        val me = Process.myUserHandle()
        val saved = listCache.read() ?: return null
        val users = saved.map { it.profile }.distinct().associateWith { userManager.getUserForSerialNumber(it) }
        return saved.mapNotNull { s ->
            val user = users[s.profile] ?: return@mapNotNull null
            val component = ComponentName.unflattenFromString(s.component) ?: return@mapNotNull null
            AppEntry("${s.component}@${s.profile}", s.label, component, user, user != me, revision = s.revision)
        }
    }

    private fun remember(apps: List<AppEntry>) {
        val before = latest
        latest = apps
        if (before != apps) listCache.write(apps.map { AppListCache.Saved(it.component.flattenToShortString(), it.label, userManager.getSerialNumberForUser(it.user), it.revision) })
    }

    private fun freshApps(): Flow<List<AppEntry>> = callbackFlow {
        val callback = object : LauncherApps.Callback() {
            private fun reload() { trySend(Unit) }

            /** Only this app's icons are thrown away; all others stay ready. */
            private fun changed(pkg: String) {
                revisions.merge(pkg, 1, Int::plus)
                iconCache.snapshot().keys.forEach { if (it.startsWith("$pkg/")) iconCache.remove(it) }
                reload()
            }
            override fun onPackageRemoved(packageName: String, user: UserHandle) = changed(packageName)
            override fun onPackageAdded(packageName: String, user: UserHandle) = changed(packageName)
            override fun onPackageChanged(packageName: String, user: UserHandle) = changed(packageName)
            override fun onPackagesAvailable(p: Array<out String>, user: UserHandle, replacing: Boolean) = reload()
            override fun onPackagesUnavailable(p: Array<out String>, user: UserHandle, replacing: Boolean) = reload()
            override fun onPackagesSuspended(p: Array<out String>, user: UserHandle) = reload()
            override fun onPackagesUnsuspended(p: Array<out String>, user: UserHandle) = reload()
        }
        launcherApps.registerCallback(callback, Handler(Looper.getMainLooper()))
        send(Unit)
        awaitClose { launcherApps.unregisterCallback(callback) }
    }
        .conflate()
        .map { loadApps().also(::remember) }

    private fun loadApps(): List<AppEntry> {
        val me = Process.myUserHandle()
        val collator = Collator.getInstance().apply { strength = Collator.PRIMARY }
        val entries = launcherApps.profiles.flatMap { user ->
            val serial = userManager.getSerialNumberForUser(user)
            val activities = try {
                launcherApps.getActivityList(null, user)
            } catch (_: SecurityException) {
                emptyList() // profile locked / in quiet mode
            }
            activities
                .filter { it.componentName.packageName != appContext.packageName }
                .map { info ->
                    val key = "${info.componentName.flattenToShortString()}@$serial"
                    infos[key] = info
                    AppEntry(
                        key = key,
                        label = info.label?.toString()?.trim().orEmpty()
                            .ifEmpty { info.componentName.packageName },
                        component = info.componentName,
                        user = user,
                        isWorkProfile = user != me,
                        // Android installs every update into a new folder. That also holds after a
                        // restart, when the count of changes starts again.
                        revision = info.applicationInfo.sourceDir.orEmpty() +
                            (revisions[info.componentName.packageName]?.let { "#$it" } ?: ""),
                    )
                }
        }
        return entries.sortedWith(compareBy(collator) { it.label })
    }

    /** Already-decoded icon, without waiting (null if it still has to be loaded). */
    fun cachedIcon(app: AppEntry, sizePx: Int, look: IconLook): ImageBitmap? =
        if (look.style == IconStyle.NONE) null else iconCache[iconKey(app, sizePx, look)]

    private fun iconKey(app: AppEntry, sizePx: Int, look: IconLook) =
        "${app.key}|$sizePx|${look.style}|${look.shape}|${look.ink}|${look.accent}|${app.customIcon.orEmpty()}|${app.revision}"

    /** Icon in the given [look]. Decoded and drawn off the main thread. */
    suspend fun icon(app: AppEntry, sizePx: Int, look: IconLook): ImageBitmap? {
        if (look.style == IconStyle.NONE) return null
        // Cache hits return at once, without a thread hop.
        iconCache[iconKey(app, sizePx, look)]?.let { return it }
        return withContext(iconThreads) {
            // Right after the start the list may still be the saved one: then ask for this app alone.
            val info = infos[app.key]
                ?: runCatching { launcherApps.resolveActivity(Intent().setComponent(app.component), app.user) }.getOrNull()
                ?: return@withContext null
            val night = appContext.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            val saved = "$ICON_VERSION|${Build.TIME}|$night|${iconKey(app, sizePx, look)}"
            val bitmap = disk.get(saved)?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                ?.takeIf { it.width == sizePx && it.height == sizePx }
                ?: draw(info, app, sizePx, look)?.also { save(saved, it) }
                ?: return@withContext null
            bitmap.asImageBitmap().also { iconCache.put(iconKey(app, sizePx, look), it) }
        }
    }

    private fun draw(info: LauncherActivityInfo, app: AppEntry, sizePx: Int, look: IconLook): Bitmap? {
        // Unbadged: the tile can't show the work badge, so rows show a "Work" label.
        val icon = runCatching { info.getIcon(0) }.getOrNull() ?: return null
        return IconRenderer.render(icon, look, sizePx, app.customIcon)
    }

    private fun save(key: String, bitmap: Bitmap) {
        val bytes = ByteArrayOutputStream()
        if (bitmap.compress(Bitmap.CompressFormat.PNG, 100, bytes)) disk.put(key, bytes.toByteArray())
    }

    /** Clears out icons of old looks and old app versions. */
    suspend fun tidyIcons() = withContext(iconThreads) { disk.trim(MAX_SAVED_ICONS) }

    // ---- app shortcuts ("New message", …) --------------------------------------------

    /** What the app offers on long-press; only the default launcher may ask. */
    suspend fun shortcuts(app: AppEntry): List<AppShortcut> = withContext(Dispatchers.IO) {
        runCatching {
            if (!launcherApps.hasShortcutHostPermission()) return@runCatching emptyList()
            val query = LauncherApps.ShortcutQuery()
                .setPackage(app.component.packageName)
                .setActivity(app.component)
                .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST)
            launcherApps.getShortcuts(query, app.user).orEmpty()
                .filter { it.isEnabled }
                .sortedWith(compareBy({ !it.isDeclaredInManifest }, { it.rank }))
                .take(MAX_SHORTCUTS)
                .map { AppShortcut(it.id, (it.shortLabel ?: it.longLabel ?: it.id).toString()) }
        }.getOrDefault(emptyList())
    }

    fun launchShortcut(app: AppEntry, shortcut: AppShortcut) {
        launcherApps.startShortcut(app.component.packageName, shortcut.id, null, null, app.user)
    }

    fun launch(app: AppEntry) {
        launcherApps.startMainActivity(app.component, app.user, null, null)
    }

    /** Opens the main activity of [packageName] in the current profile. */
    fun launchPackage(packageName: String): Boolean {
        val info = runCatching { launcherApps.getActivityList(packageName, Process.myUserHandle()) }
            .getOrNull()?.firstOrNull() ?: return false
        launcherApps.startMainActivity(info.componentName, info.user, null, null)
        return true
    }

    fun openAppInfo(app: AppEntry) {
        launcherApps.startAppDetailsActivity(app.component, app.user, null, null)
    }
}

/** One entry of an app's long-press menu. */
data class AppShortcut(val id: String, val label: String)

private const val MAX_SHORTCUTS = 4

/** Raise when [IconRenderer] draws differently, so saved icons are drawn anew. */
private const val ICON_VERSION = 1

/** About four looks of 200 apps; a few KB each. */
private const val MAX_SAVED_ICONS = 1_000
