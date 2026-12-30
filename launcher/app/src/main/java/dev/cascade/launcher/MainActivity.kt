package dev.cascade.launcher

import android.Manifest
import android.annotation.SuppressLint
import android.app.SearchManager
import android.app.TimePickerDialog
import android.app.WallpaperManager
import android.app.role.RoleManager
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.AlarmClock
import android.provider.Settings
import android.text.format.DateFormat
import android.util.SizeF
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.ui.graphics.toArgb
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import dev.cascade.launcher.data.AppEntry
import dev.cascade.launcher.data.AppShortcut
import dev.cascade.launcher.data.AppTheme
import dev.cascade.launcher.data.Backup
import dev.cascade.launcher.data.Scene
import dev.cascade.launcher.data.WidgetSlot
import dev.cascade.launcher.notifications.DigestIntents
import dev.cascade.launcher.notifications.DigestScheduler
import dev.cascade.launcher.scene.SceneWallpaperService
import dev.cascade.launcher.ui.LauncherActions
import dev.cascade.launcher.ui.LauncherScreen
import dev.cascade.launcher.ui.WidgetController
import dev.cascade.launcher.ui.WidgetProviderEntry
import dev.cascade.launcher.ui.paletteFor
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** FragmentActivity (not plain ComponentActivity) because BiometricPrompt needs it. */
class MainActivity : FragmentActivity(), LauncherActions, WidgetController {

    private val vm: LauncherViewModel by viewModels()

    /** Fired when the user presses Home/Back while already on the home screen. */
    private val homeEvents = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    private lateinit var widgetHost: AppWidgetHost
    private val widgetManager by lazy { AppWidgetManager.getInstance(this) }

    /** Widget id that is being bound / configured right now. */
    private data class PendingWidget(val id: Int, val slot: WidgetSlot)
    private var pendingWidget: PendingWidget? = null

    private val bindWidget = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == RESULT_OK) configurePendingWidget() else cancelPendingWidget()
    }

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        refreshAccess()
        if (!granted) openAppNotificationSettings(packageName)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        dev.cascade.launcher.perf.PerfMonitor.attach(this)
        widgetHost = AppWidgetHost(applicationContext, WIDGET_HOST_ID)

        // Tapjacking protection: drop touches that arrive while another app's window
        // covers ours.
        window.decorView.filterTouchesWhenObscured = true

        // A launcher never "goes back"; Back just resets the home screen.
        onBackPressedDispatcher.addCallback(this) { homeEvents.tryEmit(Unit) }

        // While hidden apps are revealed, block screenshots, screen recording and the
        // recents thumbnail.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.CREATED) {
                vm.hiddenUnlocked.collect { unlocked ->
                    if (unlocked) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }
        }

        // Free widget ids that were allocated but never saved (e.g. the app was killed
        // in the middle of adding a widget).
        lifecycleScope.launch {
            val s = vm.currentSettings()
            val known = s.widgets.toSet() + s.quickWidget + s.todayWidget
            runCatching { widgetHost.appWidgetIds }.getOrNull()
                ?.filter { it !in known && it != pendingWidget?.id }
                ?.forEach { widgetHost.deleteAppWidgetId(it) }
        }

        handleIntent(intent, fromNewIntent = false)

        // Status/navigation bar icons and wallpaper follow the chosen theme.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.CREATED) {
                vm.windowStyle.collect { (theme, scene) -> applyWindowTheme(theme, scene) }
            }
        }

        setContent {
            LauncherScreen(vm = vm, homeEvents = homeEvents, actions = this, widgets = this)
        }
    }

    private fun applyWindowTheme(theme: AppTheme, scene: Scene) {
        val palette = paletteFor(theme, scene)
        val bars = if (palette.isLight) {
            SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        } else {
            SystemBarStyle.dark(Color.TRANSPARENT)
        }
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        if (palette.showWallpaper) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
            window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
            // A scene paints every pixel itself; black behind it avoids a flash on start.
            val bg = if (scene != Scene.NONE) Color.BLACK else palette.background.toArgb()
            window.setBackgroundDrawable(ColorDrawable(bg))
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent, fromNewIntent = true)
    }

    private fun handleIntent(intent: Intent?, fromNewIntent: Boolean) {
        when {
            intent?.action == DigestScheduler.ACTION_SHOW_DIGEST -> vm.requestDigest()
            fromNewIntent && intent?.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_HOME) ->
                homeEvents.tryEmit(Unit)
        }
    }

    override fun onStart() {
        super.onStart()
        runCatching { widgetHost.startListening() }
    }

    override fun onResume() {
        super.onResume()
        refreshAccess()
    }

    override fun onStop() {
        super.onStop()
        runCatching { widgetHost.stopListening() }
        // Re-lock hidden apps and forget the search as soon as we leave the screen.
        vm.lockHidden()
        vm.setQuery("")
    }

    /** Several questions to the system on every way home: asked beside the animation, not in it. */
    private fun refreshAccess() {
        lifecycleScope.launch(Dispatchers.Default) {
            val context = applicationContext
            vm.setAccess(
                listener = packageName in NotificationManagerCompat.getEnabledListenerPackages(context),
                post = DigestScheduler.canPost(context),
                defaultHome = isDefaultHome(),
                wallpaper = runCatching { WallpaperManager.getInstance(context).wallpaperInfo?.packageName == packageName }.getOrDefault(false),
            )
        }
    }

    private fun isDefaultHome(): Boolean {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName == packageName
    }

    private val homeRole = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { refreshAccess() }

    /** Android's own question "use Cascade as home app?"; on older phones the settings page. */
    override fun requestDefaultHome() = guarded {
        val roles = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) getSystemService(RoleManager::class.java) else null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && roles?.isRoleAvailable(RoleManager.ROLE_HOME) == true) {
            homeRole.launch(roles.createRequestRoleIntent(RoleManager.ROLE_HOME))
        } else {
            startActivity(Intent(Settings.ACTION_HOME_SETTINGS))
        }
    }

    override suspend fun shortcuts(app: AppEntry): List<AppShortcut> = vm.shortcuts(app)

    override fun launchShortcut(app: AppEntry, shortcut: AppShortcut) = guarded { vm.launchShortcut(app, shortcut) }

    /** Pulls down the notification shade. Android has no public call for it; launchers use this one. */
    @SuppressLint("WrongConstant", "PrivateApi")
    override fun openNotificationShade() {
        runCatching {
            Class.forName("android.app.StatusBarManager").getMethod("expandNotificationsPanel").invoke(getSystemService("statusbar"))
        }.onFailure { toast(R.string.shade_unavailable) } // never fail silently
    }

    // ---- LauncherActions -------------------------------------------------------------

    override fun launch(app: AppEntry) = guarded { vm.launch(app) }

    override fun launchPackage(packageName: String) = guarded {
        if (!vm.launchPackage(packageName)) toast(R.string.cannot_open)
    }

    override fun openNotification(packageName: String, key: String): Boolean {
        if (runCatching { DigestIntents.open(key) }.getOrDefault(false)) return true
        launchPackage(packageName)
        return false
    }

    override fun openAppInfo(app: AppEntry) = guarded { vm.openAppInfo(app) }

    override fun uninstall(app: AppEntry) = guarded {
        startActivity(
            Intent(Intent.ACTION_DELETE, Uri.fromParts("package", app.component.packageName, null)),
        )
    }

    override fun webSearch(query: String) = guarded {
        startActivity(Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, query))
    }

    override fun openUsageAccess() {
        val withPackage = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.fromParts("package", packageName, null))
        try {
            startActivity(withPackage)
        } catch (_: ActivityNotFoundException) {
            guarded { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
        }
    }

    override fun setLiveWallpaper() {
        val component = ComponentName(this, SceneWallpaperService::class.java)
        try {
            startActivity(
                Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
                    .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, component),
            )
        } catch (e: ActivityNotFoundException) {
            guarded { startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER)) }
        }
    }

    override fun openClock() = guarded {
        startActivity(Intent(AlarmClock.ACTION_SHOW_ALARMS))
    }

    override fun openNotificationAccess() = guarded {
        val component = ComponentName(this, dev.cascade.launcher.notifications.NotificationFilterService::class.java)
        val direct = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component.flattenToString())
        } else {
            null
        }
        try {
            startActivity(direct ?: Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
    }

    override fun requestPostNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun openAppNotificationSettings(packageName: String) = guarded {
        startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
        )
    }

    override fun pickDigestTime() {
        TimePickerDialog(
            this,
            android.R.style.Theme_DeviceDefault_Dialog_Alert,
            { _, hour, minute -> vm.addDigestTime(hour * 60 + minute) },
            20,
            0,
            DateFormat.is24HourFormat(this),
        ).show()
    }

    override fun requestUnlockHidden() = withScreenLock(R.string.unlock_title, R.string.unlock_subtitle) { vm.unlockHidden() }

    // ---- backup ---------------------------------------------------------------------

    private val backupTarget = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        backup(uri, R.string.backup_saved) { file, password ->
            val bytes = vm.lockedBackup(password)
            withContext(Dispatchers.IO) { checkNotNull(contentResolver.openOutputStream(file, "wt")).use { it.write(bytes) } }
        }
    }

    private val backupSource = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        backup(uri, R.string.backup_loaded) { file, password ->
            val bytes = withContext(Dispatchers.IO) {
                checkNotNull(contentResolver.openInputStream(file)).use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val part = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(part)
                        if (n < 0) break
                        out.write(part, 0, n)
                        if (out.size() > Backup.MAX_BYTES) throw Backup.NotABackup() // picked a video by mistake
                    }
                    out.toByteArray()
                }
            }
            vm.restoreBackup(bytes, password)
        }
    }

    private fun backup(uri: Uri?, done: Int, work: suspend (Uri, CharArray) -> Unit) {
        val password = vm.backupPassword
        vm.backupPassword = null
        if (uri == null) return // cancelled
        lifecycleScope.launch {
            val message = try {
                work(uri, checkNotNull(password))
                done
            } catch (e: CancellationException) {
                throw e
            } catch (_: Backup.WrongPassword) {
                R.string.backup_wrong_password
            } catch (_: Backup.NotABackup) {
                R.string.backup_not_a_backup
            } catch (_: Exception) {
                R.string.backup_failed
            } finally {
                password?.fill('\u0000')
            }
            Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
        }
    }

    override fun saveBackup(password: String) {
        lifecycleScope.launch {
            val pick = {
                vm.backupPassword = password.toCharArray()
                openPicker { backupTarget.launch("Cascade-${java.time.LocalDate.now()}.cascade") }
            }
            // The file would name the hidden apps, so it needs the same key as looking at them.
            if (vm.currentSettings().hidden.isEmpty()) pick()
            else withScreenLock(R.string.backup_title, R.string.backup_unlock_subtitle) { pick() }
        }
    }

    override fun loadBackup(password: String) {
        vm.backupPassword = password.toCharArray()
        openPicker { backupSource.launch(arrayOf("*/*")) }
    }

    private fun openPicker(open: () -> Unit) {
        try {
            open()
        } catch (_: ActivityNotFoundException) {
            vm.backupPassword = null
            Toast.makeText(this, R.string.backup_failed, Toast.LENGTH_LONG).show()
        }
    }

    private fun withScreenLock(title: Int, subtitle: Int, onUnlocked: () -> Unit) {
        // STRONG|DEVICE_CREDENTIAL is only supported from API 30; older devices fall back
        // to WEAK|DEVICE_CREDENTIAL. Either way, a screen lock is required.
        val authenticators = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            BIOMETRIC_STRONG or DEVICE_CREDENTIAL
        } else {
            BIOMETRIC_WEAK or DEVICE_CREDENTIAL
        }
        if (BiometricManager.from(this).canAuthenticate(authenticators) !=
            BiometricManager.BIOMETRIC_SUCCESS
        ) {
            Toast.makeText(this, R.string.no_screen_lock, Toast.LENGTH_LONG).show()
            return
        }
        val prompt = BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onUnlocked()
                }
            },
        )
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle(getString(title))
                .setSubtitle(getString(subtitle))
                .setAllowedAuthenticators(authenticators)
                .setConfirmationRequired(false)
                .build(),
        )
    }

    // ---- WidgetController ------------------------------------------------------------

    override fun providers(): List<WidgetProviderEntry> {
        val profiles = getSystemService(LauncherApps::class.java)?.profiles.orEmpty()
        return profiles
            .flatMap { user -> runCatching { widgetManager.getInstalledProvidersForProfile(user) }.getOrDefault(emptyList()) }
            .map { info ->
                WidgetProviderEntry(
                    key = "${info.provider.flattenToShortString()}@${info.profile.hashCode()}",
                    appLabel = appLabel(info.provider.packageName),
                    label = info.loadLabel(packageManager) ?: info.provider.shortClassName,
                    widthDp = pxToDp(info.minWidth),
                    heightDp = pxToDp(info.minHeight),
                    info = info,
                    configurable = info.configure != null,
                )
            }
            .sortedWith(compareBy({ it.appLabel.lowercase() }, { it.label.lowercase() }))
    }

    override fun add(entry: WidgetProviderEntry, slot: WidgetSlot) {
        val info = entry.info ?: return
        val id = widgetHost.allocateAppWidgetId()
        pendingWidget = PendingWidget(id, slot)
        if (widgetManager.bindAppWidgetIdIfAllowed(id, info.profile, info.provider, null)) {
            configurePendingWidget()
        } else {
            // Android asks the user once per provider: "Allow Cascade to create widgets?"
            try {
                bindWidget.launch(
                    Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
                        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile),
                )
            } catch (_: ActivityNotFoundException) {
                cancelPendingWidget()
            }
        }
    }

    private fun configurePendingWidget() {
        val p = pendingWidget ?: return
        val info = widgetManager.getAppWidgetInfo(p.id) ?: return cancelPendingWidget()
        val optional = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL != 0
        // For the Today card, always show the setup screen: that's where a task app lets you
        // pick a list or filter such as "important only".
        if (info.configure != null && (!optional || p.slot == WidgetSlot.TODAY)) {
            try {
                widgetHost.startAppWidgetConfigureActivityForResult(this, p.id, 0, REQUEST_CONFIGURE_WIDGET, null)
            } catch (_: ActivityNotFoundException) {
                finishPendingWidget()
            } catch (_: SecurityException) {
                cancelPendingWidget()
            }
        } else {
            finishPendingWidget()
        }
    }

    @Deprecated("Needed for AppWidgetHost.startAppWidgetConfigureActivityForResult")
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_CONFIGURE_WIDGET) {
            if (resultCode == RESULT_OK) finishPendingWidget() else cancelPendingWidget()
        }
    }

    private fun finishPendingWidget() {
        val p = pendingWidget ?: return
        pendingWidget = null
        vm.addWidget(p.id, p.slot) { old -> widgetHost.deleteAppWidgetId(old) }
    }

    private fun cancelPendingWidget() {
        pendingWidget?.let { widgetHost.deleteAppWidgetId(it.id) }
        pendingWidget = null
    }

    override fun canConfigure(id: Int): Boolean = widgetManager.getAppWidgetInfo(id)?.configure != null

    override fun configure(id: Int) {
        try {
            // The widget updates itself afterwards; nothing to do with the result.
            widgetHost.startAppWidgetConfigureActivityForResult(this, id, 0, REQUEST_RECONFIGURE_WIDGET, null)
        } catch (_: ActivityNotFoundException) {
            toast(R.string.cannot_open)
        } catch (_: SecurityException) {
            // Some apps only allow their setup screen right after the widget is added.
            toast(R.string.widget_reconfigure_failed)
        }
    }

    override fun remove(id: Int) {
        vm.removeWidget(id)
        widgetHost.deleteAppWidgetId(id)
    }

    override fun createView(context: Context, id: Int): View? {
        val info = widgetManager.getAppWidgetInfo(id) ?: return null
        return widgetHost.createView(this, id, info)
    }

    override fun label(id: Int): String? =
        widgetManager.getAppWidgetInfo(id)?.loadLabel(packageManager)

    override fun defaultHeightDp(id: Int): Int {
        val info = widgetManager.getAppWidgetInfo(id) ?: return 160
        val cells = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) info.targetCellHeight * 100 else 0
        return maxOf(pxToDp(info.minHeight), cells, 120).coerceAtMost(480)
    }

    override fun resize(id: Int, widthDp: Int, heightDp: Int) {
        runCatching {
            val options = widgetManager.getAppWidgetOptions(id)
            if (options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH) == widthDp &&
                options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT) == heightDp
            ) return
            options.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, widthDp)
            options.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, widthDp)
            options.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, heightDp)
            options.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, heightDp)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                options.putParcelableArrayList(
                    AppWidgetManager.OPTION_APPWIDGET_SIZES,
                    arrayListOf(SizeF(widthDp.toFloat(), heightDp.toFloat())),
                )
            }
            widgetManager.updateAppWidgetOptions(id, options)
        }
    }

    // ---- helpers ---------------------------------------------------------------------

    private fun appLabel(pkg: String): String = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    private fun pxToDp(px: Int): Int = (px / resources.displayMetrics.density).roundToInt()

    private fun toast(res: Int) = Toast.makeText(this, res, Toast.LENGTH_SHORT).show()

    private inline fun guarded(block: () -> Unit) {
        try {
            block()
        } catch (_: ActivityNotFoundException) {
            toast(R.string.cannot_open)
        } catch (_: SecurityException) {
            toast(R.string.cannot_open)
        } catch (_: IllegalStateException) {
            toast(R.string.cannot_open)
        }
    }

    private companion object {
        const val WIDGET_HOST_ID = 0x0CA5
        const val REQUEST_CONFIGURE_WIDGET = 0x0CA6
        const val REQUEST_RECONFIGURE_WIDGET = 0x0CA7
    }
}
