package dev.cascade.launcher.data

import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.text.Collator
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap

class AppEntry(
    /** Stable id: component + user serial (survives reboots, distinguishes work profile). */
    val key: String,
    val label: String,
    val component: ComponentName,
    val user: UserHandle,
    val isWorkProfile: Boolean,
) {
    /** Lower-case, accent-free label used for matching. */
    val searchKey: String = normalize(label)

    /** Section letter for the alphabet rail. */
    val letter: String = searchKey.firstOrNull()
        ?.takeIf { it.isLetter() }
        ?.uppercaseChar()
        ?.toString()
        ?: "#"

    override fun equals(other: Any?) = other is AppEntry && other.key == key && other.label == label
    override fun hashCode() = key.hashCode()
}

private val MARKS = Regex("\\p{Mn}+")
fun normalize(s: String): String =
    Normalizer.normalize(s, Normalizer.Form.NFD).replace(MARKS, "").lowercase().trim()

/**
 * Reads launchable activities through [LauncherApps] (works for the main and work profile
 * and needs no QUERY_ALL_PACKAGES) and pushes a fresh list whenever apps change.
 */
class AppRepository(context: Context) {
    private val appContext = context.applicationContext
    private val launcherApps = appContext.getSystemService(LauncherApps::class.java)
    private val userManager = appContext.getSystemService(UserManager::class.java)
    private val infos = ConcurrentHashMap<String, LauncherActivityInfo>()
    private val iconCache = LruCache<String, ImageBitmap>(300)

    fun apps(): Flow<List<AppEntry>> = callbackFlow {
        val callback = object : LauncherApps.Callback() {
            private fun changed() {
                iconCache.evictAll()
                trySend(Unit)
            }
            override fun onPackageRemoved(packageName: String, user: UserHandle) = changed()
            override fun onPackageAdded(packageName: String, user: UserHandle) = changed()
            override fun onPackageChanged(packageName: String, user: UserHandle) = changed()
            override fun onPackagesAvailable(p: Array<out String>, user: UserHandle, replacing: Boolean) = changed()
            override fun onPackagesUnavailable(p: Array<out String>, user: UserHandle, replacing: Boolean) = changed()
            override fun onPackagesSuspended(p: Array<out String>, user: UserHandle) = changed()
            override fun onPackagesUnsuspended(p: Array<out String>, user: UserHandle) = changed()
        }
        launcherApps.registerCallback(callback, Handler(Looper.getMainLooper()))
        send(Unit)
        awaitClose { launcherApps.unregisterCallback(callback) }
    }
        .conflate()
        .map { loadApps() }
        .flowOn(Dispatchers.IO)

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
                    )
                }
        }
        return entries.sortedWith(compareBy(collator) { it.label })
    }

    /** Icon in the chosen [style]; [tint] (ARGB) colors monochrome glyphs. */
    suspend fun icon(app: AppEntry, sizePx: Int, style: IconStyle, tint: Int): ImageBitmap? = withContext(Dispatchers.IO) {
        if (style == IconStyle.NONE) return@withContext null
        val cacheKey = "${app.key}|$sizePx|$style|$tint"
        iconCache[cacheKey]?.let { return@withContext it }
        val info = infos[app.key] ?: return@withContext null
        val bitmap = when (style) {
            IconStyle.COLOR -> runCatching { info.getBadgedIcon(0) }.getOrNull()?.toBitmap(sizePx, sizePx)
            // Unbadged: monochrome can't show the work badge, so rows show a "Work" label.
            else -> runCatching { info.getIcon(0) }.getOrNull()?.let { IconRenderer.monochrome(it, sizePx, tint) }
        } ?: return@withContext null
        bitmap.asImageBitmap().also { iconCache.put(cacheKey, it) }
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
