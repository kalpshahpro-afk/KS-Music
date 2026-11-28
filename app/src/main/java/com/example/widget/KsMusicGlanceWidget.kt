package com.example.widget

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.BitmapShader
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.MainActivity
import com.example.R
import com.example.audio.KsMusicPlaybackService
import com.example.data.KsMusicDatabase
import com.example.data.TrackEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume

private const val WIDGET_PREFS = "ks_music_widget_state"
private const val KEY_TITLE = "title"
private const val KEY_ARTIST = "artist"
private const val KEY_IS_PLAYING = "is_playing"
private const val KEY_ART_RES_NAME = "artwork_res_name"
private const val KEY_ART_PATH = "artwork_path"
private const val KEY_ACCENT_ARGB = "accent_argb"
private const val DEFAULT_ACCENT_ARGB = 0xFF8BB8E8.toInt()

private val ACTION_KEY = ActionParameters.Key<String>("ks_widget_transport_action")
private const val CMD_PREV = "prev"
private const val CMD_PLAY_PAUSE = "play_pause"
private const val CMD_NEXT = "next"

data class WidgetPlaybackSnapshot(
    val title: String,
    val artist: String,
    val isPlaying: Boolean,
    val artworkResName: String?,
    val artworkPath: String?,
    val accentArgb: Int
)

object KsMusicWidgetUpdater {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var lastPushedSnapshot: WidgetPlaybackSnapshot? = null

    @Volatile
    private var pendingUpdateJob: kotlinx.coroutines.Job? = null

    fun readSnapshot(context: Context): WidgetPlaybackSnapshot {
        val prefs = context.getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
        return WidgetPlaybackSnapshot(
            title = prefs.getString(KEY_TITLE, "KS Music") ?: "KS Music",
            artist = prefs.getString(KEY_ARTIST, "12-Band Studio DSP") ?: "12-Band Studio DSP",
            isPlaying = prefs.getBoolean(KEY_IS_PLAYING, false),
            artworkResName = prefs.getString(KEY_ART_RES_NAME, null),
            artworkPath = prefs.getString(KEY_ART_PATH, null),
            accentArgb = prefs.getInt(KEY_ACCENT_ARGB, DEFAULT_ACCENT_ARGB)
        )
    }

    private fun scheduleCoalescedWidgetPush(appContext: Context, candidate: WidgetPlaybackSnapshot) {
        if (lastPushedSnapshot == candidate) return
        lastPushedSnapshot = candidate
        pendingUpdateJob?.cancel()
        pendingUpdateJob = scope.launch {
            kotlinx.coroutines.delay(250L)
            runCatching { KsMusicGlanceWidget().updateAll(appContext) }
        }
    }

    fun updateFromTrack(
        context: Context,
        track: TrackEntity?,
        isPlaying: Boolean,
        accentArgb: Int = DEFAULT_ACCENT_ARGB
    ) {
        val appContext = context.applicationContext
        val trackTitle = track?.title
        val trackArtist = track?.artist
        val hasTrack = track != null
        val trackArtRes = track?.artworkResName
        val trackArtPath = track?.artworkPath

        scope.launch {
            val existing = readSnapshot(appContext)
            val candidate = WidgetPlaybackSnapshot(
                title = trackTitle ?: existing.title,
                artist = trackArtist ?: existing.artist,
                isPlaying = isPlaying,
                artworkResName = if (hasTrack) trackArtRes else existing.artworkResName,
                artworkPath = if (hasTrack) trackArtPath else existing.artworkPath,
                accentArgb = accentArgb
            )
            if (lastPushedSnapshot == candidate) return@launch

            val prefs = appContext.getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
            prefs.edit().apply {
                putString(KEY_TITLE, candidate.title)
                putString(KEY_ARTIST, candidate.artist)
                putString(KEY_ART_RES_NAME, candidate.artworkResName)
                putString(KEY_ART_PATH, candidate.artworkPath)
                putBoolean(KEY_IS_PLAYING, candidate.isPlaying)
                putInt(KEY_ACCENT_ARGB, candidate.accentArgb)
                apply()
            }
            scheduleCoalescedWidgetPush(appContext, candidate)
        }
    }

    fun updateFromPlayer(context: Context, player: Player) {
        val appContext = context.applicationContext
        val item = player.currentMediaItem
        val meta = item?.mediaMetadata
        val title = meta?.title?.toString()?.takeIf { it.isNotBlank() }
        val artist = meta?.artist?.toString()?.takeIf { it.isNotBlank() }
        val isPlaying = player.isPlaying
        val mediaIdRaw = item?.mediaId
        val mediaIdLong = mediaIdRaw?.toLongOrNull()
        val ytVideoId = com.example.ytmusic.YouTubeMusicExtractorService.extractVideoId(mediaIdRaw)

        scope.launch {
            val existing = readSnapshot(appContext)
            var resolvedTitle = title ?: existing.title
            var resolvedArtist = artist ?: existing.artist
            var resolvedResName = existing.artworkResName
            var resolvedPath = existing.artworkPath

            if (mediaIdLong != null || ytVideoId != null) {
                runCatching {
                    val db = KsMusicDatabase.getInstance(appContext)
                    val track = when {
                        mediaIdLong != null -> db.trackDao().getTrackById(mediaIdLong)
                        ytVideoId != null -> db.trackDao().getTrackByVideoId(ytVideoId)
                        else -> null
                    }
                    if (track != null) {
                        resolvedTitle = track.title
                        resolvedArtist = track.artist
                        resolvedResName = track.artworkResName
                        resolvedPath = track.artworkPath
                    }
                }
            }

            val candidate = WidgetPlaybackSnapshot(
                title = resolvedTitle,
                artist = resolvedArtist,
                isPlaying = isPlaying,
                artworkResName = resolvedResName,
                artworkPath = resolvedPath,
                accentArgb = existing.accentArgb
            )
            if (lastPushedSnapshot == candidate) return@launch

            val prefs = appContext.getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
            prefs.edit()
                .putBoolean(KEY_IS_PLAYING, candidate.isPlaying)
                .putString(KEY_TITLE, candidate.title)
                .putString(KEY_ARTIST, candidate.artist)
                .putString(KEY_ART_RES_NAME, candidate.artworkResName)
                .putString(KEY_ART_PATH, candidate.artworkPath)
                .apply()

            scheduleCoalescedWidgetPush(appContext, candidate)
        }
    }
}

class KsMusicGlanceWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val (snapshot, artworkBitmap) = withContext(Dispatchers.IO) {
            val snap = KsMusicWidgetUpdater.readSnapshot(context)
            val bmp = loadRoundedArtworkBitmap(
                context = context,
                artworkResName = snap.artworkResName,
                artworkPath = snap.artworkPath,
                targetPx = 160,
                radiusPx = 24f
            )
            snap to bmp
        }

        provideContent {
            KsMusicWidgetContent(
                snapshot = snapshot,
                artworkBitmap = artworkBitmap
            )
        }
    }
}

@Composable
private fun KsMusicWidgetContent(
    snapshot: WidgetPlaybackSnapshot,
    artworkBitmap: Bitmap?
) {
    val accentColor = Color(snapshot.accentArgb)
    val luminousWhite = Color(0xFFF4F7FC)
    val secondaryInk = Color(0xFF9EB0C7)

    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(ImageProvider(R.drawable.bg_widget_studio_glass))
            .cornerRadius(24.dp)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = GlanceModifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Album Artwork (tapping launches KS Music)
            Box(
                modifier = GlanceModifier
                    .size(84.dp)
                    .cornerRadius(16.dp)
                    .clickable(actionStartActivity<MainActivity>()),
                contentAlignment = Alignment.Center
            ) {
                if (artworkBitmap != null) {
                    Image(
                        provider = ImageProvider(artworkBitmap),
                        contentDescription = "Album artwork",
                        contentScale = ContentScale.Crop,
                        modifier = GlanceModifier
                            .fillMaxSize()
                            .cornerRadius(16.dp)
                    )
                } else {
                    Image(
                        provider = ImageProvider(R.drawable.ic_launcher_foreground),
                        contentDescription = "KS Music",
                        contentScale = ContentScale.Fit,
                        modifier = GlanceModifier.fillMaxSize()
                    )
                }
            }

            Spacer(modifier = GlanceModifier.width(14.dp))

            // Track Metadata + Studio Transport Controls
            Column(
                modifier = GlanceModifier
                    .defaultWeight()
                    .fillMaxHeight(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Header & Metadata (tapping opens KS Music)
                Column(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .clickable(actionStartActivity<MainActivity>())
                ) {
                    Text(
                        text = if (snapshot.isPlaying) "KS MUSIC · PLAYING" else "KS MUSIC · STUDIO DSP",
                        style = TextStyle(
                            color = ColorProvider(accentColor),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        maxLines = 1
                    )
                    Spacer(modifier = GlanceModifier.height(2.dp))
                    Text(
                        text = snapshot.title,
                        style = TextStyle(
                            color = ColorProvider(luminousWhite),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1
                    )
                    Text(
                        text = snapshot.artist,
                        style = TextStyle(
                            color = ColorProvider(secondaryInk),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Normal
                        ),
                        maxLines = 1
                    )
                }

                Spacer(modifier = GlanceModifier.height(8.dp))

                // Transport Controls Row
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalAlignment = Alignment.Start
                ) {
                    // Previous
                    Box(
                        modifier = GlanceModifier
                            .size(40.dp)
                            .cornerRadius(20.dp)
                            .clickable(
                                actionRunCallback<KsMusicWidgetActionCallback>(
                                    actionParametersOf(ACTION_KEY to CMD_PREV)
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            provider = ImageProvider(R.drawable.ic_widget_prev),
                            contentDescription = "Previous track",
                            modifier = GlanceModifier.size(22.dp)
                        )
                    }

                    Spacer(modifier = GlanceModifier.width(10.dp))

                    // Play / Pause luminous studio ring
                    Box(
                        modifier = GlanceModifier
                            .size(44.dp)
                            .background(ImageProvider(R.drawable.bg_widget_play_circle))
                            .cornerRadius(22.dp)
                            .clickable(
                                actionRunCallback<KsMusicWidgetActionCallback>(
                                    actionParametersOf(ACTION_KEY to CMD_PLAY_PAUSE)
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            provider = ImageProvider(
                                if (snapshot.isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play
                            ),
                            contentDescription = if (snapshot.isPlaying) "Pause" else "Play",
                            modifier = GlanceModifier.size(24.dp)
                        )
                    }

                    Spacer(modifier = GlanceModifier.width(10.dp))

                    // Next
                    Box(
                        modifier = GlanceModifier
                            .size(40.dp)
                            .cornerRadius(20.dp)
                            .clickable(
                                actionRunCallback<KsMusicWidgetActionCallback>(
                                    actionParametersOf(ACTION_KEY to CMD_NEXT)
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            provider = ImageProvider(R.drawable.ic_widget_next),
                            contentDescription = "Next track",
                            modifier = GlanceModifier.size(22.dp)
                        )
                    }
                }
            }
        }
    }
}

class KsMusicWidgetActionCallback : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters
    ) {
        val cmd = parameters[ACTION_KEY] ?: return
        val appContext = context.applicationContext

        withContext(Dispatchers.Main) {
            val token = SessionToken(appContext, ComponentName(appContext, KsMusicPlaybackService::class.java))
            val future = MediaController.Builder(appContext, token).buildAsync()
            val controller = suspendCancellableCoroutine<MediaController?> { cont ->
                future.addListener(
                    {
                        val result = runCatching { future.get() }.getOrNull()
                        if (cont.isActive) cont.resume(result)
                    },
                    ContextCompat.getMainExecutor(appContext)
                )
            } ?: return@withContext

            try {
                // If user tapped a widget control after cold boot before opening the app,
                // hydrate the MediaController from persisted Room queue or tracks first.
                if (controller.mediaItemCount == 0) {
                    val tracksToQueue = withContext(Dispatchers.IO) {
                        val db = KsMusicDatabase.getInstance(appContext)
                        val persisted = db.queueDao().getQueueSnapshot()
                        val all = db.trackDao().getAllTracksSnapshot()
                        if (persisted.isNotEmpty()) {
                            val byId = all.associateBy { it.id }
                            persisted.mapNotNull { byId[it.trackId] }.ifEmpty { all }
                        } else {
                            all
                        }
                    }
                    if (tracksToQueue.isNotEmpty()) {
                        val items = tracksToQueue.map { t ->
                            MediaItem.Builder()
                                .setMediaId(t.id.toString())
                                .setUri(Uri.parse(t.contentUri))
                                .setMediaMetadata(
                                    MediaMetadata.Builder()
                                        .setTitle(t.title)
                                        .setArtist(t.artist)
                                        .setAlbumTitle(t.album)
                                        .build()
                                )
                                .build()
                        }
                        controller.setMediaItems(items, 0, 0L)
                        controller.prepare()
                    }
                }

                when (cmd) {
                    CMD_PREV -> {
                        if (controller.currentPosition > 3500L) {
                            controller.seekTo(0L)
                        } else if (controller.hasPreviousMediaItem()) {
                            controller.seekToPreviousMediaItem()
                        } else if (controller.mediaItemCount > 0) {
                            controller.seekTo(controller.mediaItemCount - 1, 0L)
                        }
                        controller.play()
                    }
                    CMD_PLAY_PAUSE -> {
                        if (controller.isPlaying) {
                            controller.pause()
                        } else {
                            if (controller.playbackState == Player.STATE_ENDED) {
                                controller.seekTo(0L)
                            }
                            controller.play()
                        }
                    }
                    CMD_NEXT -> {
                        if (controller.hasNextMediaItem()) {
                            controller.seekToNextMediaItem()
                        } else if (controller.mediaItemCount > 0) {
                            controller.seekTo(0, 0L)
                        }
                        controller.play()
                    }
                }

                KsMusicWidgetUpdater.updateFromPlayer(appContext, controller)
            } finally {
                MediaController.releaseFuture(future)
            }
        }
    }
}

class KsMusicWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = KsMusicGlanceWidget()
}

private fun loadRoundedArtworkBitmap(
    context: Context,
    artworkResName: String?,
    artworkPath: String?,
    targetPx: Int,
    radiusPx: Float
): Bitmap? {
    val source: Bitmap = runCatching {
        when {
            !artworkPath.isNullOrBlank() && File(artworkPath).exists() -> {
                decodeSampledFile(artworkPath, targetPx)
            }
            !artworkResName.isNullOrBlank() -> {
                val resId = context.resources.getIdentifier(artworkResName, "drawable", context.packageName)
                if (resId != 0) decodeSampledResource(context, resId, targetPx) else null
            }
            else -> null
        }
    }.getOrNull() ?: return null

    return try {
        val scaled = Bitmap.createScaledBitmap(source, targetPx, targetPx, true)
        if (scaled != source) source.recycle()
        val output = Bitmap.createBitmap(targetPx, targetPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = BitmapShader(scaled, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
        canvas.drawRoundRect(RectF(0f, 0f, targetPx.toFloat(), targetPx.toFloat()), radiusPx, radiusPx, paint)
        scaled.recycle()
        output
    } catch (_: Exception) {
        source
    }
}

private fun decodeSampledFile(path: String, reqSize: Int): Bitmap? {
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, opts)
    opts.inSampleSize = computeInSampleSize(opts.outWidth, opts.outHeight, reqSize)
    opts.inJustDecodeBounds = false
    return BitmapFactory.decodeFile(path, opts)
}

private fun decodeSampledResource(context: Context, resId: Int, reqSize: Int): Bitmap? {
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeResource(context.resources, resId, opts)
    opts.inSampleSize = computeInSampleSize(opts.outWidth, opts.outHeight, reqSize)
    opts.inJustDecodeBounds = false
    return BitmapFactory.decodeResource(context.resources, resId, opts)
}

private fun computeInSampleSize(width: Int, height: Int, reqSize: Int): Int {
    var sample = 1
    if (width > reqSize || height > reqSize) {
        val halfW = width / 2
        val halfH = height / 2
        while (halfW / sample >= reqSize && halfH / sample >= reqSize) {
            sample *= 2
        }
    }
    return sample.coerceAtLeast(1)
}
