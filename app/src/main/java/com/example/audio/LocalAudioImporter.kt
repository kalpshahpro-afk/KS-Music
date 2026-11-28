package com.example.audio

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.example.data.TrackEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

data class AudioImportSummary(
    val addedTracks: List<TrackEntity>,
    val skippedUnsupported: Int
)

/**
 * Zero-permission Storage Access Framework (SAF) audio importer supporting individual files
 * (OpenMultipleDocuments) and recursive folders (OpenDocumentTree) for MP3, FLAC, WAV, AAC, and OGG.
 * Extracts genre, folderName, and parentTreeUri to support Folders browsing and sidecar .lrc lookup.
 */
class LocalAudioImporter(private val context: Context) {

    private val supportedExtensions = setOf("mp3", "flac", "wav", "aac", "m4a", "ogg", "opus")

    private val artworkCacheDir: File by lazy {
        File(context.filesDir, "artwork_cache").apply { mkdirs() }
    }

    suspend fun extractTracksFromFileUris(uris: List<Uri>): AudioImportSummary = withContext(Dispatchers.IO) {
        val tracks = mutableListOf<TrackEntity>()
        var skipped = 0

        for (uri in uris) {
            tryTakePersistablePermission(uri)
            val entity = readAudioMetadata(
                uri = uri,
                fallbackName = queryDisplayName(uri),
                folderName = extractFolderFromUri(uri),
                parentTreeUri = null
            )
            if (entity != null) {
                tracks += entity
            } else {
                skipped++
            }
        }
        AudioImportSummary(addedTracks = tracks, skippedUnsupported = skipped)
    }

    suspend fun extractTracksFromFolderTree(treeUri: Uri): AudioImportSummary = withContext(Dispatchers.IO) {
        tryTakePersistablePermission(treeUri)
        val root = DocumentFile.fromTreeUri(context, treeUri)
            ?: return@withContext AudioImportSummary(emptyList(), 0)

        val tracks = mutableListOf<TrackEntity>()
        var skipped = 0

        fun walk(doc: DocumentFile, currentFolderName: String, depth: Int) {
            if (depth > 8) return
            for (child in doc.listFiles()) {
                if (child.isDirectory) {
                    walk(child, child.name ?: currentFolderName, depth + 1)
                } else if (child.isFile) {
                    val name = child.name ?: ""
                    val ext = name.substringAfterLast('.', "").lowercase()
                    val mime = child.type?.lowercase() ?: ""
                    if (ext in supportedExtensions || mime.startsWith("audio/")) {
                        val entity = readAudioMetadata(
                            uri = child.uri,
                            fallbackName = name,
                            folderName = currentFolderName,
                            parentTreeUri = treeUri.toString()
                        )
                        if (entity != null) {
                            tracks += entity
                        } else {
                            skipped++
                        }
                    }
                }
            }
        }

        walk(root, root.name ?: "Imported Folder", 0)
        AudioImportSummary(addedTracks = tracks, skippedUnsupported = skipped)
    }

    private fun tryTakePersistablePermission(uri: Uri) {
        try {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: SecurityException) {
        } catch (_: IllegalArgumentException) {
        }
    }

    private fun extractFolderFromUri(uri: Uri): String {
        val decoded = Uri.decode(uri.lastPathSegment ?: return "Imports")
        val clean = decoded.substringAfterLast(':')
        val parent = clean.substringBeforeLast('/', "")
        return parent.substringAfterLast('/').ifBlank { "Imports" }
    }

    private fun queryDisplayName(uri: Uri): String? {
        return try {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val col = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (col >= 0) cursor.getString(col) else null
                } else {
                    null
                }
            }
        } catch (_: Exception) {
            uri.lastPathSegment
        }
    }

    private fun readAudioMetadata(
        uri: Uri,
        fallbackName: String?,
        folderName: String,
        parentTreeUri: String?
    ): TrackEntity? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)

            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val rawTitle = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.takeIf { it.isNotBlank() }
            val cleanFallback = fallbackName
                ?.substringAfterLast('/')
                ?.substringBeforeLast('.')
                ?.takeIf { it.isNotBlank() }
                ?: "Untitled Track"

            val title = rawTitle ?: cleanFallback
            val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?.takeIf { it.isNotBlank() }
                ?: "Unknown Artist"
            val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                ?.takeIf { it.isNotBlank() }
                ?: "Local Import"
            val genre = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: "Unknown Genre"
            val mimeType = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)
                ?: context.contentResolver.getType(uri)

            val formatBadge = detectFormatBadge(fallbackName, mimeType)

            val artFilePath = retriever.embeddedPicture?.let { artBytes ->
                saveArtworkToCache(uri.toString(), artBytes)
            }

            TrackEntity(
                contentUri = uri.toString(),
                title = title,
                artist = artist,
                album = album,
                durationMs = durationMs.coerceAtLeast(1000L),
                audioFormat = formatBadge,
                artworkPath = artFilePath,
                artworkResName = null,
                isDemo = false,
                demoKey = null,
                addedAt = System.currentTimeMillis(),
                genre = genre,
                folderName = folderName.ifBlank { "Imports" },
                parentTreeUri = parentTreeUri,
                isFavorite = false
            )
        } catch (_: Exception) {
            null
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun detectFormatBadge(fileName: String?, mimeType: String?): String {
        val ext = fileName?.substringAfterLast('.', "")?.lowercase()
        val mime = mimeType?.lowercase() ?: ""
        return when {
            ext == "flac" || "flac" in mime -> "FLAC"
            ext == "wav" || "wav" in mime -> "WAV"
            ext == "mp3" || "mpeg" in mime -> "MP3"
            ext == "aac" || ext == "m4a" || "aac" in mime || "mp4" in mime -> "AAC"
            ext == "ogg" || ext == "opus" || "ogg" in mime || "opus" in mime -> "OGG"
            else -> ext?.uppercase()?.take(4)?.ifBlank { "AUDIO" } ?: "AUDIO"
        }
    }

    private fun saveArtworkToCache(uriString: String, bytes: ByteArray): String? {
        return try {
            val hash = MessageDigest.getInstance("SHA-1")
                .digest(uriString.toByteArray())
                .joinToString("") { "%02x".format(it) }
                .take(16)
            val file = File(artworkCacheDir, "art_$hash.jpg")
            if (file.exists() && file.length() > 0L) {
                return file.absolutePath
            }

            val maxEdgePx = 600
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)

            if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                var sampleSize = 1
                var w = bounds.outWidth
                var h = bounds.outHeight
                while (w / 2 >= maxEdgePx || h / 2 >= maxEdgePx) {
                    w /= 2
                    h /= 2
                    sampleSize *= 2
                }
                val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
                val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
                if (decoded != null) {
                    val largest = maxOf(decoded.width, decoded.height)
                    val finalBmp = if (largest > maxEdgePx) {
                        val scale = maxEdgePx.toFloat() / largest.toFloat()
                        val targetW = (decoded.width * scale).toInt().coerceAtLeast(1)
                        val targetH = (decoded.height * scale).toInt().coerceAtLeast(1)
                        Bitmap.createScaledBitmap(decoded, targetW, targetH, true).also {
                            if (it != decoded) decoded.recycle()
                        }
                    } else {
                        decoded
                    }
                    try {
                        FileOutputStream(file).use { out ->
                            finalBmp.compress(Bitmap.CompressFormat.JPEG, 88, out)
                        }
                    } finally {
                        finalBmp.recycle()
                    }
                    return file.absolutePath
                }
            }

            FileOutputStream(file).use { it.write(bytes) }
            file.absolutePath
        } catch (_: Exception) {
            null
        }
    }
}
