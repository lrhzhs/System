package app.musiccore.plugin

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.media.audiofx.Equalizer
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.webkit.WebView
import java.security.MessageDigest
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.activity.result.ActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.tauri.PermissionState
import app.tauri.annotation.ActivityCallback
import app.tauri.annotation.Command
import app.tauri.annotation.InvokeArg
import app.tauri.annotation.Permission
import app.tauri.annotation.PermissionCallback
import app.tauri.annotation.TauriPlugin
import app.tauri.plugin.Channel
import app.tauri.plugin.Invoke
import app.tauri.plugin.JSArray
import app.tauri.plugin.JSObject
import app.tauri.plugin.Plugin
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import java.io.File
import kotlin.math.abs
import kotlin.math.ln

@InvokeArg
class UrlArgs {
    var url: String = ""
}

@InvokeArg
class SecretArgs {
    var key: String = ""
    var value: String? = null
}

@InvokeArg
class EventHandlerArgs {
    lateinit var handler: Channel
}

@InvokeArg
class ItemArg {
    var path: String = ""
    var title: String = ""
    var artist: String = ""
    var album: String = ""
    var durationMs: Long = 0
}

@InvokeArg
class SetListArgs {
    var items: Array<ItemArg> = arrayOf()
    var index: Int = 0
    var startMs: Long = 0
    var play: Boolean = false
    var repeat: String = "off"
}

@InvokeArg
class JumpArgs {
    var index: Int = 0
    var play: Boolean = true
}

@InvokeArg
class SeekArgs {
    var positionMs: Long = 0
}

@InvokeArg
class VolumeArgs {
    var volume: Float = 1f
}

@InvokeArg
class EqArgs {
    var enabled: Boolean = false
    var gains: DoubleArray = DoubleArray(10)
    var preamp: Double = 0.0
}

/**
 * Android half of tauri-plugin-musiccore. Rust sends the whole play-order list; ExoPlayer
 * (inside [MusicCoreService]) plays it, also in the background, and this plugin reports
 * transitions back to Rust through a channel.
 */
@TauriPlugin(
    permissions = [
        Permission(strings = [Manifest.permission.READ_MEDIA_AUDIO], alias = "audio"),
        Permission(strings = [Manifest.permission.READ_EXTERNAL_STORAGE], alias = "storage"),
    ]
)
@InvokeArg
class AuthorizeArgs {
    var interactive: Boolean = false
}

@InvokeArg
class TokenArgs {
    var token: String = ""
}

/** Read-only YouTube access: the only scope MusicCore asks for. */
private const val YOUTUBE_SCOPE = "https://www.googleapis.com/auth/youtube.readonly"

class MusicCorePlugin(private val activity: Activity) : Plugin(activity) {
    private val main = Handler(Looper.getMainLooper())
    private var controller: MediaController? = null
    private var connecting = false
    private val pending = ArrayList<(MediaController) -> Unit>()
    private var events: Channel? = null
    /** Report the next start (after an explicit load or jump) once playback really runs. */
    private var announce = false
    private var equalizer: Equalizer? = null
    private var eqSettings: EqArgs? = null

    /** Space the system bars, display cutout and keyboard take, in CSS px (edge-to-edge layout). */
    private var insets = intArrayOf(0, 0, 0, 0)
    private var webView: WebView? = null

    override fun load(webView: WebView) {
        super.load(webView)
        this.webView = webView
        // The page has its own sizes; Android's font-size setting would make every text larger
        // than the layout allows (the "everything is too big" effect on phones).
        webView.settings.textZoom = 100
        ViewCompat.setOnApplyWindowInsetsListener(webView) { v, all ->
            val bars = all.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = all.getInsets(WindowInsetsCompat.Type.ime())
            val d = v.resources.displayMetrics.density
            val next = intArrayOf(
                (bars.top / d).toInt(), (bars.right / d).toInt(),
                (maxOf(bars.bottom, ime.bottom) / d).toInt(), (bars.left / d).toInt()
            )
            if (!next.contentEquals(insets)) {
                insets = next
                pushInsets()
            }
            all
        }
        ViewCompat.requestApplyInsets(webView)
    }

    private fun insetsJson() = JSObject().put("top", insets[0]).put("right", insets[1]).put("bottom", insets[2]).put("left", insets[3])

    /** Sets --mc-safe-top/right/bottom/left on the page (also read at start through `systemInsets`). */
    private fun pushInsets() {
        val (t, r, b, l) = insets.toList()
        val js = "(function(s){if(!s)return;s.setProperty('--mc-safe-top','${t}px');s.setProperty('--mc-safe-right','${r}px');" +
            "s.setProperty('--mc-safe-bottom','${b}px');s.setProperty('--mc-safe-left','${l}px')})(document.documentElement&&document.documentElement.style)"
        main.post { webView?.evaluateJavascript(js, null) }
    }

    @Command
    fun systemInsets(invoke: Invoke) {
        invoke.resolve(insetsJson())
    }

    private fun send(obj: JSObject) {
        try {
            events?.send(obj)
        } catch (_: Exception) {
        }
    }

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val c = controller ?: return
            val auto = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT
            if (auto || (announce && c.playWhenReady)) {
                announce = false
                send(JSObject().put("type", "started").put("index", c.currentMediaItemIndex))
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            val c = controller ?: return
            if (isPlaying) {
                applyEq()
                if (announce) {
                    announce = false
                    send(JSObject().put("type", "started").put("index", c.currentMediaItemIndex))
                } else {
                    // Sound starts only now (after loading, buffering or a seek): the position
                    // the app took when it asked to play was measured too early.
                    send(JSObject().put("type", "resync"))
                }
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            // Notification, headset button, audio focus loss, headphones unplugged …
            send(JSObject().put("type", "external").put("playing", playWhenReady))
        }

        override fun onPlaybackStateChanged(state: Int) {
            if (state == Player.STATE_ENDED) send(JSObject().put("type", "ended"))
        }

        override fun onPlayerError(error: PlaybackException) {
            val c = controller ?: return
            send(
                JSObject().put("type", "error")
                    .put("index", c.currentMediaItemIndex)
                    .put("message", error.errorCodeName + ": " + (error.message ?: ""))
            )
        }
    }

    /** Runs `block` on the main thread with a connected controller (connects on first use). */
    private fun withController(block: (MediaController) -> Unit) {
        main.post {
            val c = controller
            if (c != null) {
                block(c)
                return@post
            }
            pending.add(block)
            if (connecting) return@post
            connecting = true
            val token = SessionToken(activity, ComponentName(activity, MusicCoreService::class.java))
            val future = MediaController.Builder(activity, token).buildAsync()
            future.addListener({
                connecting = false
                try {
                    val ctrl = future.get()
                    ctrl.addListener(listener)
                    controller = ctrl
                    val todo = ArrayList(pending)
                    pending.clear()
                    todo.forEach { it(ctrl) }
                } catch (e: Exception) {
                    pending.clear()
                    send(JSObject().put("type", "error").put("index", 0).put("message", "media service: ${e.message}"))
                }
            }, { main.post(it) })
        }
    }

    private fun toItem(a: ItemArg, i: Int): MediaItem {
        val meta = MediaMetadata.Builder()
            .setTitle(a.title)
            .setArtist(a.artist)
            .setAlbumTitle(a.album)
            .build()
        return MediaItem.Builder()
            .setMediaId("$i:${a.path}")
            .setUri(Uri.fromFile(File(a.path)))
            .setMediaMetadata(meta)
            .build()
    }

    private fun repeatMode(r: String) = when (r) {
        "one" -> Player.REPEAT_MODE_ONE
        "all" -> Player.REPEAT_MODE_ALL
        else -> Player.REPEAT_MODE_OFF
    }

    // ------------------------------------------------------------------ commands

    @Command
    fun setEventHandler(invoke: Invoke) {
        val args = invoke.parseArgs(EventHandlerArgs::class.java)
        events = args.handler
        invoke.resolve()
    }

    @Command
    fun setList(invoke: Invoke) {
        val a = invoke.parseArgs(SetListArgs::class.java)
        withController { c ->
            val items = a.items.mapIndexed { i, it -> toItem(it, i) }
            c.repeatMode = repeatMode(a.repeat)
            c.shuffleModeEnabled = false // the Rust queue already is in play order
            c.setMediaItems(items, a.index.coerceIn(0, maxOf(0, items.size - 1)), a.startMs)
            c.prepare()
            announce = a.play
            c.playWhenReady = a.play
            invoke.resolve()
        }
    }

    /** Replace everything around the current item without interrupting it. */
    @Command
    fun updateList(invoke: Invoke) {
        val a = invoke.parseArgs(SetListArgs::class.java)
        withController { c ->
            val items = a.items.mapIndexed { i, it -> toItem(it, i) }
            val cur = c.currentMediaItemIndex
            if (c.mediaItemCount == 0 || a.index !in items.indices) {
                c.setMediaItems(items, a.index.coerceAtLeast(0), 0)
            } else {
                c.removeMediaItems(cur + 1, c.mediaItemCount)
                c.addMediaItems(items.subList(a.index + 1, items.size))
                c.removeMediaItems(0, cur)
                c.addMediaItems(0, items.subList(0, a.index))
            }
            c.repeatMode = repeatMode(a.repeat)
            invoke.resolve()
        }
    }

    @Command
    fun jump(invoke: Invoke) {
        val a = invoke.parseArgs(JumpArgs::class.java)
        withController { c ->
            if (a.index in 0 until c.mediaItemCount) {
                c.seekTo(a.index, 0)
                if (c.playbackState == Player.STATE_IDLE) c.prepare()
                announce = a.play
                c.playWhenReady = a.play
            }
            invoke.resolve()
        }
    }

    @Command
    fun play(invoke: Invoke) = withController { c ->
        if (c.playbackState == Player.STATE_IDLE) c.prepare()
        c.play()
        invoke.resolve()
    }

    @Command
    fun pause(invoke: Invoke) = withController { c ->
        c.pause()
        invoke.resolve()
    }

    @Command
    fun stop(invoke: Invoke) = withController { c ->
        c.stop()
        c.clearMediaItems()
        invoke.resolve()
    }

    @Command
    fun seek(invoke: Invoke) {
        val a = invoke.parseArgs(SeekArgs::class.java)
        withController { c ->
            c.seekTo(a.positionMs)
            invoke.resolve()
        }
    }

    @Command
    fun setVolume(invoke: Invoke) {
        val a = invoke.parseArgs(VolumeArgs::class.java)
        withController { c ->
            c.volume = a.volume.coerceIn(0f, 1f)
            invoke.resolve()
        }
    }

    @Command
    fun position(invoke: Invoke) {
        val c = controller
        if (c == null) {
            invoke.resolve(JSObject().put("positionMs", 0))
            return
        }
        main.post { invoke.resolve(JSObject().put("positionMs", maxOf(0L, c.currentPosition))) }
    }

    @Command
    fun setEq(invoke: Invoke) {
        eqSettings = invoke.parseArgs(EqArgs::class.java)
        main.post {
            applyEq()
            invoke.resolve()
        }
    }

    /** Maps the 10 MusicCore bands (31 Hz … 16 kHz) onto the device's equalizer bands. */
    private fun applyEq() {
        val s = eqSettings ?: return
        val session = MusicCoreService.exoPlayer?.audioSessionId ?: return
        try {
            val flat = !s.enabled || (abs(s.preamp) < 0.01 && s.gains.all { abs(it) < 0.01 })
            if (flat) {
                equalizer?.enabled = false
                return
            }
            val eq = equalizer ?: Equalizer(0, session).also { equalizer = it }
            val range = eq.bandLevelRange // millibel
            val ours = doubleArrayOf(31.0, 62.0, 125.0, 250.0, 500.0, 1000.0, 2000.0, 4000.0, 8000.0, 16000.0)
            for (b in 0 until eq.numberOfBands) {
                val hz = eq.getCenterFreq(b.toShort()) / 1000.0
                val gain = interpolate(ours, s.gains, hz) + s.preamp
                val mb = (gain * 100).toInt().coerceIn(range[0].toInt(), range[1].toInt())
                eq.setBandLevel(b.toShort(), mb.toShort())
            }
            eq.enabled = true
        } catch (_: Exception) {
            // Device without equalizer support.
        }
    }

    private fun interpolate(freqs: DoubleArray, gains: DoubleArray, hz: Double): Double {
        if (hz <= freqs.first()) return gains.first()
        if (hz >= freqs.last()) return gains.last()
        for (i in 0 until freqs.size - 1) {
            if (hz <= freqs[i + 1]) {
                val t = (ln(hz) - ln(freqs[i])) / (ln(freqs[i + 1]) - ln(freqs[i]))
                return gains[i] + t * (gains[i + 1] - gains[i])
            }
        }
        return 0.0
    }

    // -------------------------------------------------------- library helpers

    private fun audioAlias() = if (Build.VERSION.SDK_INT >= 33) "audio" else "storage"

    @Command
    fun requestAudioPermission(invoke: Invoke) {
        if (getPermissionState(audioAlias()) == PermissionState.GRANTED) {
            invoke.resolve(JSObject().put("granted", true))
        } else {
            requestPermissionForAlias(audioAlias(), invoke, "audioPermissionCallback")
        }
    }

    @PermissionCallback
    private fun audioPermissionCallback(invoke: Invoke) {
        invoke.resolve(JSObject().put("granted", getPermissionState(audioAlias()) == PermissionState.GRANTED))
    }

    /** Top-level folders that contain music, from Android's media index (e.g. /storage/emulated/0/Music). */
    @Command
    fun audioDirs(invoke: Invoke) {
        val dirs = sortedSetOf<String>()
        try {
            @Suppress("DEPRECATION")
            val col = MediaStore.Audio.Media.DATA
            activity.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, arrayOf(col), null, null, null
            )?.use { cur ->
                val i = cur.getColumnIndexOrThrow(col)
                while (cur.moveToNext()) {
                    val path = cur.getString(i) ?: continue
                    val parts = path.split('/').filter { it.isNotEmpty() }
                    // /storage/emulated/0/<Top>/…  or  /storage/<SD-ID>/<Top>/…
                    val depth = if (parts.getOrNull(1) == "emulated") 4 else 3
                    if (parts.size > depth) dirs.add("/" + parts.take(depth).joinToString("/"))
                }
            }
        } catch (_: Exception) {
        }
        val arr = JSArray()
        dirs.forEach { arr.put(it) }
        invoke.resolve(JSObject().put("dirs", arr))
    }

    /**
     * Android's own folder picker. Returns the folder as a file path (the library reads files by
     * path, with the audio permission), or null when cancelled. Folders that are not on the
     * phone's storage or SD card (e.g. cloud drives) have no path and are refused.
     */
    @Command
    fun pickFolder(invoke: Invoke) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
        startActivityForResult(invoke, intent, "folderPicked")
    }

    @ActivityCallback
    private fun folderPicked(invoke: Invoke, result: ActivityResult) {
        val uri = result.data?.data
        if (result.resultCode != Activity.RESULT_OK || uri == null) {
            invoke.resolve(JSObject().put("path", null))
            return
        }
        val path = treeToPath(uri)
        if (path == null) invoke.reject("unsupportedFolder") else invoke.resolve(JSObject().put("path", path))
    }

    private fun treeToPath(uri: Uri): String? {
        val id = try {
            DocumentsContract.getTreeDocumentId(uri)
        } catch (_: Exception) {
            return null
        }
        if (id.startsWith("raw:")) return id.removePrefix("raw:")
        if (uri.authority == "com.android.providers.downloads.documents" && id == "downloads") {
            @Suppress("DEPRECATION")
            return android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS).path
        }
        if (uri.authority != "com.android.externalstorage.documents") return null
        val volume = id.substringBefore(':')
        val rel = id.substringAfter(':', "")
        val root = if (volume == "primary") "/storage/emulated/0" else "/storage/$volume"
        return if (rel.isEmpty()) root else "$root/$rel"
    }

    // ------------------------------------------------------------- YouTube sign-in
    //
    // Google Identity Services AuthorizationClient: Google Play services keeps the grant and
    // hands out short-lived access tokens. MusicCore never sees or stores a refresh token on
    // Android. The OAuth client is the app's package name + signing certificate, registered
    // in the Google Cloud console; no client ID or secret is in the app.

    @Command
    fun youtubeAuthorize(invoke: Invoke) {
        val args = invoke.parseArgs(AuthorizeArgs::class.java)
        val request = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(YOUTUBE_SCOPE)))
            .build()
        Identity.getAuthorizationClient(activity).authorize(request)
            .addOnSuccessListener { result ->
                val pending = result.pendingIntent
                if (result.hasResolution() && pending != null) {
                    if (!args.interactive) {
                        invoke.reject("needsConsent")
                    } else {
                        startIntentSenderForResult(
                            invoke,
                            IntentSenderRequest.Builder(pending.intentSender).build(),
                            "youtubeConsentResult"
                        )
                    }
                } else {
                    resolveToken(invoke, result)
                }
            }
            .addOnFailureListener { e -> invoke.reject(e.message ?: "authorizeFailed") }
    }

    @ActivityCallback
    private fun youtubeConsentResult(invoke: Invoke, result: ActivityResult) {
        if (result.resultCode == Activity.RESULT_CANCELED) {
            invoke.reject("cancelled")
            return
        }
        try {
            resolveToken(invoke, Identity.getAuthorizationClient(activity).getAuthorizationResultFromIntent(result.data))
        } catch (e: ApiException) {
            invoke.reject("authorizeFailed: ${e.statusCode}")
        }
    }

    private fun resolveToken(invoke: Invoke, result: AuthorizationResult) {
        val token = result.accessToken
        if (token == null || !result.grantedScopes.contains(YOUTUBE_SCOPE)) {
            invoke.reject("scopeDenied")
        } else {
            invoke.resolve(JSObject().put("accessToken", token))
        }
    }

    /** Drops a token from Google Play services' cache (expired, or after revoking). */
    @Command
    fun youtubeClearToken(invoke: Invoke) {
        val args = invoke.parseArgs(TokenArgs::class.java)
        if (args.token.isEmpty()) {
            invoke.resolve()
            return
        }
        Identity.getAuthorizationClient(activity)
            .clearToken(ClearTokenRequest.builder().setToken(args.token).build())
            .addOnCompleteListener { invoke.resolve() }
    }

    /**
     * Package name and the SHA-1 of the certificate the app is signed with: what Google asks
     * for when the user registers MusicCore for YouTube sign-in. Both are public.
     */
    @Command
    fun appIdentity(invoke: Invoke) {
        val pkg = activity.packageName
        val pm = activity.packageManager
        val certs: List<ByteArray> = try {
            if (Build.VERSION.SDK_INT >= 28) {
                val si = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
                when {
                    si == null -> emptyList()
                    si.hasMultipleSigners() -> si.apkContentsSigners.map { it.toByteArray() }
                    // History is oldest first: the last one signs the app now.
                    else -> si.signingCertificateHistory.map { it.toByteArray() }
                }
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES).signatures?.map { it.toByteArray() } ?: emptyList()
            }
        } catch (e: Exception) {
            emptyList()
        }
        val sha1 = certs.lastOrNull()?.let { c ->
            MessageDigest.getInstance("SHA-1").digest(c).joinToString(":") { "%02X".format(it) }
        } ?: ""
        val r = JSObject()
        r.put("package", pkg)
        r.put("sha1", sha1)
        invoke.resolve(r)
    }

    /** A YouTube or Google page in the browser or YouTube app (the Rust side checks the link). */
    @Command
    fun openUrl(invoke: Invoke) {
        val args = invoke.parseArgs(UrlArgs::class.java)
        try {
            activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(args.url)))
            invoke.resolve()
        } catch (e: Exception) {
            invoke.reject("noBrowser")
        }
    }

    // Secrets (Nextcloud app password), encrypted with an Android Keystore key.

    @Command
    fun secretPut(invoke: Invoke) {
        val a = invoke.parseArgs(SecretArgs::class.java)
        try {
            Secrets.put(activity.applicationContext, a.key, a.value ?: "")
            invoke.resolve()
        } catch (e: Exception) {
            invoke.reject("keystore: ${e.message}")
        }
    }

    @Command
    fun secretGet(invoke: Invoke) {
        val a = invoke.parseArgs(SecretArgs::class.java)
        val ret = JSObject()
        Secrets.get(activity.applicationContext, a.key)?.let { ret.put("value", it) }
        invoke.resolve(ret)
    }

    @Command
    fun secretDelete(invoke: Invoke) {
        val a = invoke.parseArgs(SecretArgs::class.java)
        Secrets.delete(activity.applicationContext, a.key)
        invoke.resolve()
    }
}
