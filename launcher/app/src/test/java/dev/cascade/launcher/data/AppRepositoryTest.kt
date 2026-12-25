package dev.cascade.launcher.data

import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.os.Looper
import android.os.Process
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** When one app is updated, only its icon is drawn again. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppRepositoryTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val me = Process.myUserHandle()

    private fun await(what: () -> Boolean) {
        val until = System.currentTimeMillis() + 5_000
        while (!what()) {
            check(System.currentTimeMillis() < until) { "timed out" }
            shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(10)
        }
    }

    @Test fun onlyTheUpdatedAppIsDrawnAgain() {
        val service = context.getSystemService(LauncherApps::class.java)
        val shadow = shadowOf(service)
        for (p in listOf("com.one", "com.one.extra")) shadow.addActivity(me, info(p))
        val repo = AppRepository(context)
        val lists = java.util.Collections.synchronizedList(mutableListOf<List<AppEntry>>())
        val scope = CoroutineScope(Dispatchers.Default)
        scope.launch { repo.apps().collect { lists += it } }
        await { lists.isNotEmpty() }
        val look = IconLook(IconStyle.entries.first { it != IconStyle.NONE })
        val (one, extra) = lists.last().sortedBy { it.key.length }
        val oneIcon = runBlocking { repo.icon(one, 48, look) }
        val extraIcon = runBlocking { repo.icon(extra, 48, look) }
        assertNotNull(oneIcon); assertNotNull(extraIcon)

        shadow.notifyPackageAdded("com.one") // Android reports an update like this or as "changed"
        await { lists.size > 1 }
        val (oneNew, extraNew) = lists.last().sortedBy { it.key.length }
        assertNull(repo.cachedIcon(oneNew, 48, look))
        assertNotSame(oneIcon, runBlocking { repo.icon(oneNew, 48, look) })
        assertSame(extraIcon, repo.cachedIcon(extraNew, 48, look))
        assertEquals(extra, extraNew)
        scope.cancel()
    }

    /** Android has no public way to make one. */
    private fun info(pkg: String): LauncherActivityInfo {
        val activity = ActivityInfo().apply {
            packageName = pkg; name = "$pkg.Main"; nonLocalizedLabel = pkg
            applicationInfo = ApplicationInfo().apply { packageName = pkg }
        }
        val states = Class.forName("android.content.pm.IncrementalStatesInfo").declaredConstructors
            .first { c -> c.parameterTypes.firstOrNull() == Boolean::class.javaPrimitiveType }
            .let { c -> c.isAccessible = true; c.newInstance(*c.parameterTypes.map { t -> when (t) { Boolean::class.javaPrimitiveType -> false; Float::class.javaPrimitiveType -> 1f; else -> 0L } }.toTypedArray()) }
        val made = Class.forName("android.content.pm.LauncherActivityInfoInternal").declaredConstructors
            .first { it.parameterCount >= 2 && it.parameterTypes[0] == ActivityInfo::class.java }
        val internal = made.apply { isAccessible = true }
            .newInstance(*made.parameterTypes.map { t -> when (t) { ActivityInfo::class.java -> activity; states.javaClass -> states; else -> me } }.toTypedArray())
        val info = LauncherActivityInfo::class.java.declaredConstructors.first { it.parameterCount >= 2 }
        return info.apply { isAccessible = true }
            .newInstance(*info.parameterTypes.map { t -> when (t) { Context::class.java -> context; internal.javaClass -> internal; else -> me } }.toTypedArray()) as LauncherActivityInfo
    }
}
