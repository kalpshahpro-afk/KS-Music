package com.example.audio

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.DefaultAudioTrackBufferSizeProvider
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.example.MainActivity
import com.example.ytmusic.OkHttpNewPipeDownloader
import com.example.ytmusic.YT_URI_SCHEME
import com.example.ytmusic.YouTubeExtractionException
import com.example.ytmusic.YouTubeMusicExtractorService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.io.IOException

/**
 * Background Media3 MediaSessionService powering KS Music playback, lock-screen controls,
 * notification media controls, gapless playback, audio focus handling, becoming-noisy pauses,
 * non-1x speed/pitch + skip-silence compatibility, lazy YouTube stream resolution with automatic
 * 1-time retry on expiration/403, and our custom TwelveBandDspProcessor.
 */
@OptIn(UnstableApi::class)
class KsMusicPlaybackService : MediaSessionService() {

    companion object {
        const val ACTION_SET_SKIP_SILENCE = "com.example.ksmusic.SET_SKIP_SILENCE"
        const val EXTRA_SKIP_SILENCE_ENABLED = "enabled"
        val CMD_SET_SKIP_SILENCE = SessionCommand(ACTION_SET_SKIP_SILENCE, Bundle.EMPTY)

        @Volatile
        var onPlaybackStateChangedForWidget: ((Context) -> Unit)? = null

        @Volatile
        var onPlaybackErrorMessage: ((String) -> Unit)? = null
    }

    private var mediaSession: MediaSession? = null
    private var exoPlayer: ExoPlayer? = null
    private var lastRetriedVideoId: String? = null

    override fun onCreate() {
        super.onCreate()

        val dspProcessor = TwelveBandDspProcessor()
        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                val bufferSizeProvider = DefaultAudioTrackBufferSizeProvider.Builder()
                    .setMinPcmBufferDurationUs(180_000)     // 180ms headroom prevents underruns while 7ms DSP smoothing stays instant
                    .setMaxPcmBufferDurationUs(350_000)     // 350ms ceiling balances latency and stutter resilience
                    .setPcmBufferMultiplicationFactor(2)
                    .build()

                // Route speed/pitch through SonicAudioProcessor inside DefaultAudioProcessorChain
                // alongside TwelveBandDspProcessor & SilenceSkippingAudioProcessor so DSP and
                // draw-phase waveforms remain rock-solid at 0.5x..2.0x speeds and pitches.
                return DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(false)
                    .setAudioTrackBufferSizeProvider(bufferSizeProvider)
                    .setAudioProcessors(arrayOf(dspProcessor))
                    .build()
            }
        }

        // Lazy ResolvingDataSource: intercepts yt://VIDEO_ID URIs on ExoPlayer's background IO loader
        // thread, resolves the best audio-only stream via NewPipeExtractor (with short in-memory cache),
        // and streams over OkHttp through the exact same DSP & playback pipeline as local files.
        val okHttpDataSourceFactory = OkHttpDataSource.Factory(OkHttpNewPipeDownloader.sharedClient)
            .setUserAgent(OkHttpNewPipeDownloader.USER_AGENT)
        val upstreamFactory = DefaultDataSource.Factory(this, okHttpDataSourceFactory)
        val resolvingDataSourceFactory = ResolvingDataSource.Factory(upstreamFactory) { dataSpec: DataSpec ->
            if (dataSpec.uri.scheme == YT_URI_SCHEME) {
                val videoId = YouTubeMusicExtractorService.extractVideoId(dataSpec.uri.toString())
                    ?: throw YouTubeExtractionException("Invalid YouTube track ID.")
                val resolved = YouTubeMusicExtractorService.resolveBestAudioStreamBlocking(videoId)
                dataSpec.withUri(Uri.parse(resolved.streamUrl))
            } else {
                dataSpec
            }
        }
        val mediaSourceFactory = DefaultMediaSourceFactory(this)
            .setDataSourceFactory(resolvingDataSourceFactory)

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        // ExoPlayer automatically handles gapless playback metadata (LAME/Xing delay & padding,
        // iTunSMPB, FLAC/Opus pre-skip) across MediaItem playlists.
        val player = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .build()

        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                com.example.widget.KsMusicWidgetUpdater.updateFromPlayer(applicationContext, player)
                onPlaybackStateChangedForWidget?.invoke(applicationContext)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    lastRetriedVideoId = null
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                lastRetriedVideoId = null
                com.example.widget.KsMusicWidgetUpdater.updateFromPlayer(applicationContext, player)
                onPlaybackStateChangedForWidget?.invoke(applicationContext)
            }

            override fun onPlayerError(error: PlaybackException) {
                val currentItem = player.currentMediaItem
                val uriStr = currentItem?.localConfiguration?.uri?.toString()
                val videoId = YouTubeMusicExtractorService.extractVideoId(uriStr)
                    ?: YouTubeMusicExtractorService.extractVideoId(currentItem?.mediaId)

                if (videoId != null && lastRetriedVideoId != videoId) {
                    // Stream URL likely expired or returned HTTP 403 — invalidate cache & retry once
                    lastRetriedVideoId = videoId
                    YouTubeMusicExtractorService.invalidateStream(videoId)
                    val resumePos = player.currentPosition.coerceAtLeast(0L)
                    val idx = player.currentMediaItemIndex.coerceAtLeast(0)
                    player.seekTo(idx, resumePos)
                    player.prepare()
                    player.play()
                } else if (videoId != null) {
                    onPlaybackErrorMessage?.invoke(YouTubeMusicExtractorService.mapFriendlyError(error))
                } else if (error.cause is IOException) {
                    onPlaybackErrorMessage?.invoke("Unable to play audio track.")
                }
            }
        })

        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val sessionActivityPendingIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val sessionCallback = object : MediaSession.Callback {
            override fun onConnect(
                session: MediaSession,
                controller: MediaSession.ControllerInfo
            ): MediaSession.ConnectionResult {
                val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS
                    .buildUpon()
                    .add(CMD_SET_SKIP_SILENCE)
                    .build()
                return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                    .setAvailableSessionCommands(sessionCommands)
                    .build()
            }

            override fun onCustomCommand(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
                customCommand: SessionCommand,
                args: Bundle
            ): ListenableFuture<SessionResult> {
                if (customCommand.customAction == ACTION_SET_SKIP_SILENCE) {
                    val enabled = args.getBoolean(EXTRA_SKIP_SILENCE_ENABLED, false)
                    player.skipSilenceEnabled = enabled
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
                return super.onCustomCommand(session, controller, customCommand, args)
            }
        }

        exoPlayer = player
        mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(sessionActivityPendingIntent)
            .setCallback(sessionCallback)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0 ||
            player.playbackState == Player.STATE_ENDED
        ) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        exoPlayer = null
        super.onDestroy()
    }
}
