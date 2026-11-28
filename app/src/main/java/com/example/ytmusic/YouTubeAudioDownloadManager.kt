package com.example.ytmusic

import android.content.Context
import android.net.Uri
import com.example.data.KsMusicDatabase
import com.example.data.TrackEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Request
import androidx.compose.runtime.Immutable
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap

@Immutable
data class YtDownloadProgress(
    val videoId: String,
    val title: String,
    val artist: String,
    val progressFraction: Float, // 0f..1f (or -1f when indeterminate)
    val bytesDownloaded: Long,
    val totalBytes: Long
)

/**
 * Cancellable, notification-free offline audio-only downloader for YouTube Music tracks.
 * Saves audio into app-private filesDir/yt_offline and caches artwork into filesDir/artwork,
 * then converts or inserts the TrackEntity as a standard local track (full EQ, ReplayGain, lyrics).
 */
class YouTubeAudioDownloadManager(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<String, Job>()

    private val _activeDownloads = MutableStateFlow<Map<String, YtDownloadProgress>>(emptyMap())
    val activeDownloads: StateFlow<Map<String, YtDownloadProgress>> = _activeDownloads.asStateFlow()

    fun isDownloading(videoId: String): Boolean = activeJobs.containsKey(videoId)

    fun startDownload(
        song: YtSongResult,
        onCompleted: (TrackEntity) -> Unit,
        onError: (String) -> Unit
    ) {
        if (activeJobs.containsKey(song.videoId)) return

        val job = scope.launch {
            val offlineDir = File(appContext.filesDir, "yt_offline").apply { mkdirs() }
            var partFile: File? = null
            try {
                updateProgress(
                    YtDownloadProgress(
                        videoId = song.videoId,
                        title = song.title,
                        artist = song.artist,
                        progressFraction = -1f,
                        bytesDownloaded = 0L,
                        totalBytes = -1L
                    )
                )

                val resolved = YouTubeMusicExtractorService.resolveBestAudioStream(
                    videoId = song.videoId,
                    forceRefresh = true
                )

                val finalFile = File(offlineDir, "yt_${song.videoId}.${resolved.fileExtension}")
                partFile = File(offlineDir, "yt_${song.videoId}.${resolved.fileExtension}.part")

                val request = Request.Builder()
                    .url(resolved.streamUrl)
                    .header("User-Agent", OkHttpNewPipeDownloader.USER_AGENT)
                    .build()

                OkHttpNewPipeDownloader.sharedClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw YouTubeExtractionException(FRIENDLY_YT_EXTRACTION_ERROR)
                    }
                    val body = response.body
                        ?: throw YouTubeExtractionException(FRIENDLY_YT_EXTRACTION_ERROR)
                    val totalBytes = body.contentLength()

                    body.byteStream().use { input ->
                        FileOutputStream(partFile).use { output ->
                            val buffer = ByteArray(16 * 1024)
                            var downloaded = 0L
                            var lastEmitMs = 0L
                            while (true) {
                                if (!isActive) throw CancellationException("Download cancelled")
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                downloaded += read

                                val now = System.currentTimeMillis()
                                if (now - lastEmitMs >= 100L) {
                                    lastEmitMs = now
                                    val frac = if (totalBytes > 0L) {
                                        (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                                    } else {
                                        -1f
                                    }
                                    updateProgress(
                                        YtDownloadProgress(
                                            videoId = song.videoId,
                                            title = song.title,
                                            artist = song.artist,
                                            progressFraction = frac,
                                            bytesDownloaded = downloaded,
                                            totalBytes = totalBytes
                                        )
                                    )
                                }
                            }
                            output.flush()
                        }
                    }
                }

                if (finalFile.exists()) finalFile.delete()
                if (!partFile.renameTo(finalFile)) {
                    partFile.copyTo(finalFile, overwrite = true)
                    partFile.delete()
                }

                // Cache thumbnail locally so album art & dynamic lighting work 100% offline
                val localArtworkPath = downloadThumbnailLocally(song.videoId, song.thumbnailUrl)
                val localUri = Uri.fromFile(finalFile).toString()

                val db = KsMusicDatabase.getInstance(appContext)
                val trackDao = db.trackDao()
                val existing = trackDao.getTrackByVideoId(song.videoId)
                    ?: trackDao.getTrackByContentUri(YouTubeMusicExtractorService.buildYtMediaUri(song.videoId))

                val savedTrack = if (existing != null) {
                    trackDao.markRemoteTrackDownloaded(
                        trackId = existing.id,
                        localUri = localUri,
                        audioFormat = resolved.formatLabel,
                        artworkPath = localArtworkPath ?: existing.artworkPath,
                        folderName = "YT Offline"
                    )
                    trackDao.getTrackById(existing.id) ?: existing.copy(
                        contentUri = localUri,
                        isRemote = false,
                        audioFormat = resolved.formatLabel,
                        artworkPath = localArtworkPath ?: existing.artworkPath,
                        folderName = "YT Offline"
                    )
                } else {
                    val entity = TrackEntity(
                        contentUri = localUri,
                        title = song.title,
                        artist = song.artist,
                        album = song.album.ifBlank { "YouTube Music" },
                        durationMs = song.durationMs,
                        audioFormat = resolved.formatLabel,
                        artworkPath = localArtworkPath,
                        artworkResName = null,
                        isDemo = false,
                        genre = "YouTube Music",
                        folderName = "YT Offline",
                        isRemote = false,
                        remoteVideoId = song.videoId,
                        thumbnailUrl = song.thumbnailUrl
                    )
                    val newId = trackDao.insertIgnore(entity)
                    if (newId > 0L) {
                        entity.copy(id = newId)
                    } else {
                        trackDao.getTrackByContentUri(localUri) ?: entity
                    }
                }

                onCompleted(savedTrack)
            } catch (_: CancellationException) {
                partFile?.delete()
            } catch (t: Throwable) {
                partFile?.delete()
                onError(YouTubeMusicExtractorService.mapFriendlyError(t))
            } finally {
                activeJobs.remove(song.videoId)
                removeProgress(song.videoId)
            }
        }

        activeJobs[song.videoId] = job
    }

    fun cancelDownload(videoId: String) {
        activeJobs.remove(videoId)?.cancel()
        removeProgress(videoId)
    }

    private fun downloadThumbnailLocally(videoId: String, thumbnailUrl: String?): String? {
        if (thumbnailUrl.isNullOrBlank()) return null
        return runCatching {
            val artDir = File(appContext.filesDir, "artwork").apply { mkdirs() }
            val outFile = File(artDir, "yt_art_$videoId.jpg")
            val req = Request.Builder()
                .url(thumbnailUrl)
                .header("User-Agent", OkHttpNewPipeDownloader.USER_AGENT)
                .build()
            OkHttpNewPipeDownloader.sharedClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val bytes = resp.body?.bytes() ?: return null
                outFile.writeBytes(bytes)
                outFile.absolutePath
            }
        }.getOrNull()
    }

    private fun updateProgress(progress: YtDownloadProgress) {
        _activeDownloads.update { current -> current + (progress.videoId to progress) }
    }

    private fun removeProgress(videoId: String) {
        _activeDownloads.update { current -> current - videoId }
    }
}
