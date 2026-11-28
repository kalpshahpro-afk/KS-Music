package com.example.lyrics

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.example.data.LyricsDao
import com.example.data.LyricsEntity
import com.example.data.TrackEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Resolves and caches track lyrics in strict priority order:
 * 1. Room cache (unless forceRefresh = true)
 * 2. Embedded audio tags (ID3v2 SYLT / USLT, Vorbis LYRICS, MP4 ©lyr)
 * 3. Sidecar .lrc file next to the audio (local file sibling OR SAF parentTreeUri)
 * 4. Opt-in LRCLIB API lookup (ONLY when onlineLyricsEnabled == true)
 */
class LyricsRepository(
    private val context: Context,
    private val lyricsDao: LyricsDao
) {

    suspend fun getOrFetchLyrics(
        track: TrackEntity,
        onlineLyricsEnabled: Boolean,
        forceRefresh: Boolean = false
    ): LyricsEntity? = withContext(Dispatchers.IO) {
        val cached = lyricsDao.getLyricsForTrack(track.id)
        if (cached != null && cached.text.isNotBlank() && !forceRefresh) {
            return@withContext cached
        }
        val preservedOffset = cached?.offsetMs ?: 0L
        val isRemoteTrack = track.isRemote || track.contentUri.startsWith("yt://")

        if (!isRemoteTrack) {
            // 1. Embedded tags (USLT / SYLT / Vorbis / MP4)
            val embedded = EmbeddedLyricsReader.extract(context, track.contentUri)
            if (embedded != null && embedded.text.isNotBlank()) {
                val entity = LyricsEntity(
                    trackId = track.id,
                    synced = embedded.synced,
                    text = embedded.text,
                    offsetMs = preservedOffset,
                    source = embedded.tagType
                )
                lyricsDao.upsertLyrics(entity)
                return@withContext entity
            }

            // 2. Sidecar .lrc file next to the audio (file:// sibling or SAF folder tree)
            val sidecarText = loadSidecarLrc(track)
            if (!sidecarText.isNullOrBlank()) {
                val parsed = LrcParser.parse(sidecarText)
                val entity = LyricsEntity(
                    trackId = track.id,
                    synced = parsed.isSynced,
                    text = sidecarText,
                    offsetMs = if (preservedOffset != 0L) preservedOffset else parsed.headerOffsetMs,
                    source = "Sidecar .lrc"
                )
                lyricsDao.upsertLyrics(entity)
                return@withContext entity
            }
        }

        // 3. Opt-in LRCLIB online lookup (strictly gated behind Settings toggle, default OFF)
        if (onlineLyricsEnabled && !track.isDemo) {
            val remote = fetchFromLrclib(track)
            if (remote != null) {
                val entity = remote.copy(offsetMs = preservedOffset)
                lyricsDao.upsertLyrics(entity)
                return@withContext entity
            }
        } else if (onlineLyricsEnabled) {
            // Also allow opt-in test lookup if a demo track had no sidecar
            val remote = fetchFromLrclib(track)
            if (remote != null) {
                val entity = remote.copy(offsetMs = preservedOffset)
                lyricsDao.upsertLyrics(entity)
                return@withContext entity
            }
        }

        // If forceRefresh found nothing new, return cached if available
        if (forceRefresh && cached != null && cached.text.isNotBlank()) cached else null
    }

    suspend fun importManualLrc(track: TrackEntity, lrcUri: Uri): LyricsEntity? = withContext(Dispatchers.IO) {
        val text = try {
            context.contentResolver.openInputStream(lrcUri)?.bufferedReader()?.use { it.readText() }
        } catch (_: Exception) {
            null
        } ?: return@withContext null

        val trimmed = text.trim()
        if (trimmed.isEmpty()) return@withContext null

        val parsed = LrcParser.parse(trimmed)
        val existingOffset = lyricsDao.getLyricsForTrack(track.id)?.offsetMs ?: parsed.headerOffsetMs
        val entity = LyricsEntity(
            trackId = track.id,
            synced = parsed.isSynced,
            text = trimmed,
            offsetMs = existingOffset,
            source = "Local .lrc"
        )
        lyricsDao.upsertLyrics(entity)
        entity
    }

    suspend fun saveOffsetMs(trackId: Long, offsetMs: Long) = withContext(Dispatchers.IO) {
        lyricsDao.updateOffsetMs(trackId, offsetMs)
    }

    private fun loadSidecarLrc(track: TrackEntity): String? {
        val uri = Uri.parse(track.contentUri)

        // Case A: Local file:// URI (e.g. demo studio tracks or direct file path)
        if (uri.scheme == "file") {
            val audioPath = uri.path ?: return null
            val audioFile = File(audioPath)
            val lrcFile = File(audioFile.parentFile, "${audioFile.nameWithoutExtension}.lrc")
            if (lrcFile.exists() && lrcFile.canRead()) {
                return try {
                    lrcFile.readText(Charsets.UTF_8)
                } catch (_: Exception) {
                    null
                }
            }
            return null
        }

        // Case B: SAF Folder tree URI saved during folder import
        val treeUriStr = track.parentTreeUri ?: return null
        val displayName = resolveDisplayName(uri) ?: return null
        val baseStem = displayName.substringBeforeLast('.', displayName)
        if (baseStem.isBlank()) return null

        val targetLrcName = "$baseStem.lrc"
        return try {
            val treeRoot = DocumentFile.fromTreeUri(context, Uri.parse(treeUriStr)) ?: return null
            val matchedLrc = findLrcInDocumentTree(treeRoot, targetLrcName, maxDepth = 4) ?: return null
            context.contentResolver.openInputStream(matchedLrc.uri)?.bufferedReader()?.use { it.readText() }
        } catch (_: Exception) {
            null
        }
    }

    private fun findLrcInDocumentTree(dir: DocumentFile, targetName: String, maxDepth: Int): DocumentFile? {
        if (maxDepth <= 0) return null
        val children = dir.listFiles()
        // Check direct files first
        children.firstOrNull { file ->
            file.isFile && file.name.equals(targetName, ignoreCase = true)
        }?.let { return it }

        // Then recurse into subdirectories
        for (child in children) {
            if (child.isDirectory) {
                findLrcInDocumentTree(child, targetName, maxDepth - 1)?.let { return it }
            }
        }
        return null
    }

    private fun resolveDisplayName(uri: Uri): String? {
        return try {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun fetchFromLrclib(track: TrackEntity): LyricsEntity? {
        val encTrack = URLEncoder.encode(track.title, "UTF-8")
        val encArtist = URLEncoder.encode(track.artist, "UTF-8")
        val durationSec = (track.durationMs / 1000L).coerceAtLeast(1L)
        val includeAlbum = !track.isRemote &&
            track.album.isNotBlank() &&
            !track.album.equals("YouTube Music", ignoreCase = true)

        if (includeAlbum) {
            val encAlbum = URLEncoder.encode(track.album, "UTF-8")
            val withAlbum = queryLrclibEndpoint(
                track.id,
                "https://lrclib.net/api/get?track_name=$encTrack&artist_name=$encArtist&album_name=$encAlbum&duration=$durationSec"
            )
            if (withAlbum != null) return withAlbum
        }

        return queryLrclibEndpoint(
            track.id,
            "https://lrclib.net/api/get?track_name=$encTrack&artist_name=$encArtist&duration=$durationSec"
        )
    }

    private fun queryLrclibEndpoint(trackId: Long, endpoint: String): LyricsEntity? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 6000
                readTimeout = 6000
                setRequestProperty("User-Agent", "KS-Music-Android/1.0")
                setRequestProperty("Accept", "application/json")
            }

            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                return null
            }

            val body = connection.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val synced = json.optString("syncedLyrics", "").trim()
            val plain = json.optString("plainLyrics", "").trim()

            when {
                synced.isNotEmpty() && synced != "null" -> LyricsEntity(
                    trackId = trackId,
                    synced = true,
                    text = synced,
                    offsetMs = 0L,
                    source = "LRCLIB"
                )
                plain.isNotEmpty() && plain != "null" -> LyricsEntity(
                    trackId = trackId,
                    synced = false,
                    text = plain,
                    offsetMs = 0L,
                    source = "LRCLIB"
                )
                else -> null
            }
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }
}
