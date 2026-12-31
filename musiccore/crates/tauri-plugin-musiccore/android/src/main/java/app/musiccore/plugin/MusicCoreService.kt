package app.musiccore.plugin

import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mp3.Mp3Extractor
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/**
 * Plays music in the background. Media3 shows the media notification (play/pause/next/previous,
 * lock screen, Bluetooth and headset buttons) and keeps the process alive as a foreground
 * service only while something is playing.
 */
class MusicCoreService : MediaSessionService() {
    private var session: MediaSession? = null

    @OptIn(UnstableApi::class) // extractor flags for exact seeking
    override fun onCreate() {
        super.onCreate()
        val attrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        // Exact seeking: MP3s without a seek table (or with Xing's rough 100-step table) would
        // otherwise land up to seconds away from the asked position, and lyrics would lag.
        val extractors = DefaultExtractorsFactory()
            .setMp3ExtractorFlags(Mp3Extractor.FLAG_ENABLE_INDEX_SEEKING)
            .setConstantBitrateSeekingEnabled(true)
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(this, extractors))
            .setAudioAttributes(attrs, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true) // headphones unplugged -> pause
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        exoPlayer = player
        session = MediaSession.Builder(this, player).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    /** App swiped away: keep playing if music runs, otherwise end the service. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        session?.run {
            player.release()
            release()
        }
        session = null
        exoPlayer = null
        super.onDestroy()
    }

    companion object {
        /** Same process: the plugin reads the audio session id for the equalizer. */
        @Volatile
        var exoPlayer: ExoPlayer? = null
    }
}
