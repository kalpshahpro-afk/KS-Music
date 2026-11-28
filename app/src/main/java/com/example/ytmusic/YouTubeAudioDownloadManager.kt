package com.example.ytmusic

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Immutable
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
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap

@Immutable
data class YtDownloadProgress(
    val videoId: String,
    val title: String,
    val artist: String,
    val progressFraction: Float, // 0f..1f (or -1f when indeterminate / queued)
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val isQueued: Boolean = false
)

/**
 * Cancellable, notification-free offline audio-only downloader for YouTube Music tracks.
 * Enforces a strict concurrency limit of at most [MAX_CONCURRENT_DOWNLOADS] (2) active transfers
 * via a fair queue semaphore so battery, radio, and disk I/O stay bounded.
 */
class YouTubeAudioDownloadManager(context: Context) {

    companion object {
        const val MAX_CONCURRENT_DOWNLOADS = 2
    }

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val concurrencyGate = Semaphore(permits = MAX_CONCURRENT_DOWNLOADS)
    private val activeJobs = ConcurrentHashMap<String, Job>()

    private val _activeDownloads = MutableStateFlow<Map<String, YtDownloadProgress>>(emptyMap())
    val activeDownloads: StateFlow<Map<String, YtDownloadProgress>> = _activeDownloads.asStateFlow()

    fun isDownloading(videoId: String): Boolean = activeJobs.containsKey(videoId)

    fun enqueueBatch(
        songs: List<YtSongResult>,
        onEachCompleted: (TrackEntity) -> Unit,
        onEachError: (String) -> Unit
    ): Int {
        var queuedCount = 0
        for (song in songs) {
            if (!activeJobs.containsKey(song.videoId)) {
                startDownload(song, onEachCompleted, onEachError)
                queuedCount++
            }
        }
        return queuedCount
    }

    fun startDownload(
        song: YtSongResult,
        onCompleted: (TrackEntity) -> Unit,
        onError: (String) -> Unit
    ) {
        if (activeJobs.containsKey(song.videoId)) return

        // Show immediately as queued until one of the 2 transfer permits is acquired
        updateProgress(
            YtDownloadProgress(
                videoId = song.videoId,
                title = song.title,
                artist = song.artist,
                progressFraction = -1f,
                bytesDownloaded = 0L,
                totalBytes = -1L,
                isQueued = true
            )
        )

        val job = scope.launch {
            var partFile: File? = null
            try {
                concurrencyGate.withPermit {
                    if (!isActive) throw CancellationException("Download cancelled")
                    val offlineDir = File(appContext.filesDir, "yt_offline").apply { mkdirs() }

                    updateProgress(
                        YtDownloadProgress(
                            videoId = song.videoId,
                            title = song.title,
                            artist = song.artist,
                            progressFraction = -1f,
                            bytesDownloaded = 0L,
                            totalBytes = -1L,
                            isQueued = false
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
                                                totalBytes = totalBytes,
                                                isQueued = false
                                            )
                                        )
                                    }
                                }
                                output.flush()
                            }
                        }
                    }

                    val activePart = partFile
                    if (finalFile.exists()) finalFile.delete()
                    if (activePart != null && !activePart.renameTo(finalFile)) {
                        activePart.copyTo(finalFile, overwrite = true)
                        activePart.delete()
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
                }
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

    fun cancelAll() {
        val keys = activeJobs.keys.toList()
        keys.forEach { key ->
            activeJobs.remove(key)?.cancel()
        }
        _activeDownloads.value = emptyMap()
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
