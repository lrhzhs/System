package dev.cascade.launcher

import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.AlarmClock
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import dev.cascade.launcher.data.AppEntry
import dev.cascade.launcher.ui.CascadeTheme
import dev.cascade.launcher.ui.LauncherActions
import dev.cascade.launcher.ui.LauncherScreen
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch

/** FragmentActivity (not plain ComponentActivity) because BiometricPrompt needs it. */
class MainActivity : FragmentActivity(), LauncherActions {

    private val vm: LauncherViewModel by viewModels()

    /** Fired when the user presses Home/Back while already on the home screen. */
    private val homeEvents = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)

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

        setContent {
            CascadeTheme {
                LauncherScreen(vm = vm, homeEvents = homeEvents, actions = this)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_HOME)) {
            homeEvents.tryEmit(Unit)
        }
    }

    override fun onStop() {
        super.onStop()
        // Re-lock hidden apps and forget the search as soon as we leave the screen.
        vm.lockHidden()
        vm.setQuery("")
    }

    // ---- LauncherActions -------------------------------------------------------------

    override fun launch(app: AppEntry) = guarded { vm.launch(app) }

    override fun openAppInfo(app: AppEntry) = guarded { vm.openAppInfo(app) }

    override fun uninstall(app: AppEntry) = guarded {
        startActivity(
            Intent(Intent.ACTION_DELETE, Uri.fromParts("package", app.component.packageName, null)),
        )
    }

    override fun webSearch(query: String) = guarded {
        startActivity(Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, query))
    }

    override fun openClock() = guarded {
        startActivity(Intent(AlarmClock.ACTION_SHOW_ALARMS))
    }

    override fun requestUnlockHidden() {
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
                    vm.unlockHidden()
                }
            },
        )
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle(getString(R.string.unlock_title))
                .setSubtitle(getString(R.string.unlock_subtitle))
                .setAllowedAuthenticators(authenticators)
                .setConfirmationRequired(false)
                .build(),
        )
    }

    private inline fun guarded(block: () -> Unit) {
        try {
            block()
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.cannot_open, Toast.LENGTH_SHORT).show()
        } catch (_: SecurityException) {
            Toast.makeText(this, R.string.cannot_open, Toast.LENGTH_SHORT).show()
        } catch (_: IllegalStateException) {
            Toast.makeText(this, R.string.cannot_open, Toast.LENGTH_SHORT).show()
        }
    }
}
