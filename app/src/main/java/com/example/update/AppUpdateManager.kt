package com.example.update

import android.content.Context
import com.example.BuildConfig
import com.example.ytmusic.OkHttpNewPipeDownloader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/**
 * Single source of truth for GitHub release update endpoints and APK asset naming.
 */
object AppUpdateConfig {
    const val OWNER = "kalpshahpro-afk"
    const val REPO = "KS-Music"
    const val ASSET_NAME = "KS-Music.apk"

    /**
     * Google Play build: apps distributed through Google Play must not update themselves, so the
     * GitHub-release updater (version check, APK download, package-installer hand-off) is disabled.
     * The `main` branch has this set to `true` for the sideloaded GitHub APK.
     */
    const val IN_APP_UPDATES_ENABLED = false

    const val REPO_URL = "https://github.com/$OWNER/$REPO"
    const val LATEST_RELEASE_API_URL = "https://api.github.com/repos/$OWNER/$REPO/releases/latest"
    const val DIRECT_DOWNLOAD_URL = "https://github.com/$OWNER/$REPO/releases/latest/download/$ASSET_NAME"
    const val UPDATES_CACHE_SUBDIR = "updates"
    const val AUTO_CHECK_INTERVAL_MS = 12L * 60L * 60L * 1000L
}

/**
 * Semantic x.y.z version comparator stripping optional leading "v" / "V" prefixes
 * and pre-release suffixes (e.g. "-beta1") for numeric comparison.
 */
object AppVersionComparator {

    fun normalizeTag(raw: String): String {
        return raw.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('-')
            .substringBefore('+')
            .trim()
    }

    fun parseNumericParts(raw: String): List<Int>? {
        val cleaned = normalizeTag(raw)
        if (cleaned.isBlank()) return null
        val tokens = cleaned.split('.')
        if (tokens.isEmpty() || tokens.size > 4) return null
        val parsed = tokens.map { part ->
            part.toIntOrNull()?.takeIf { it >= 0 } ?: return null
        }
        return when (parsed.size) {
            1 -> listOf(parsed[0], 0, 0)
            2 -> listOf(parsed[0], parsed[1], 0)
            else -> parsed
        }
    }

    /**
     * Compares [candidate] against [current].
     * Returns > 0 if [candidate] is newer, 0 if equal, < 0 if older.
     * Returns null if either version cannot be parsed as numeric x.y.z.
     */
    fun compare(candidate: String, current: String): Int? {
        val a = parseNumericParts(candidate) ?: return null
        val b = parseNumericParts(current) ?: return null
        val maxLen = maxOf(a.size, b.size)
        for (i in 0 until maxLen) {
            val av = a.getOrElse(i) { 0 }
            val bv = b.getOrElse(i) { 0 }
            if (av != bv) return av.compareTo(bv)
        }
        return 0
    }

    fun isNewer(candidateTag: String, currentVersion: String): Boolean {
        return (compare(candidateTag, currentVersion) ?: 0) > 0
    }

    /**
     * Extracts a lowercase 64-char hex SHA-256 hash from GitHub's asset `digest` field
     * (e.g. `"sha256:abcdef..."`) or returns null if absent/unsupported.
     */
    fun extractExpectedSha256(digestField: String?): String? {
        val raw = digestField?.trim().orEmpty()
        if (raw.isBlank()) return null
        val hex = when {
            raw.startsWith("sha256:", ignoreCase = true) -> raw.substringAfter(':').trim()
            raw.length == 64 && raw.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' } -> raw
            else -> return null
        }
        return if (hex.length == 64 && hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
            hex.lowercase()
        } else {
            null
        }
    }

    fun verifySha256Digest(actualHex: String, digestField: String?): Boolean {
        val expected = extractExpectedSha256(digestField) ?: return true
        return actualHex.trim().equals(expected, ignoreCase = true)
    }
}

data class AppReleaseInfo(
    val tagName: String,
    val normalizedVersion: String,
    val releaseName: String,
    val releaseNotes: String,
    val htmlUrl: String,
    val apkDownloadUrl: String?,
    val apkSizeBytes: Long,
    val apkDigest: String?
)

sealed class UpdateCheckResult {
    data class UpdateAvailable(val release: AppReleaseInfo) : UpdateCheckResult()
    data class UpToDate(val latestVersion: String) : UpdateCheckResult()
    data class Error(val friendlyMessage: String) : UpdateCheckResult()
}

sealed class ApkDownloadResult {
    data class Success(val apkFile: File) : ApkDownloadResult()
    data class Error(val friendlyMessage: String) : ApkDownloadResult()
}

class AppUpdateRepository(private val context: Context) {

    suspend fun checkLatestRelease(
        currentVersion: String = BuildConfig.VERSION_NAME
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url(AppUpdateConfig.LATEST_RELEASE_API_URL)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "KS-Music/${currentVersion}")
                .build()

            OkHttpNewPipeDownloader.sharedClient.newCall(request).execute().use { response ->
                when (response.code) {
                    404 -> return@withContext UpdateCheckResult.Error(
                        "No published releases found yet."
                    )
                    403, 429 -> return@withContext UpdateCheckResult.Error(
                        "GitHub rate limit reached. Try again later or download from browser."
                    )
                    in 200..299 -> {
                        val body = response.body?.string().orEmpty()
                        if (body.isBlank()) {
                            return@withContext UpdateCheckResult.Error("Received an empty response from GitHub.")
                        }
                        val release = parseReleaseJson(body)
                            ?: return@withContext UpdateCheckResult.Error("Could not read release metadata.")
                        if (AppVersionComparator.isNewer(release.tagName, currentVersion)) {
                            UpdateCheckResult.UpdateAvailable(release)
                        } else {
                            UpdateCheckResult.UpToDate(release.normalizedVersion)
                        }
                    }
                    else -> UpdateCheckResult.Error(
                        "Couldn't check for updates (HTTP ${response.code})."
                    )
                }
            }
        } catch (e: IOException) {
            UpdateCheckResult.Error("Unable to reach GitHub. Check your connection and try again.")
        } catch (_: Exception) {
            UpdateCheckResult.Error("Couldn't check for updates right now.")
        }
    }

    suspend fun downloadAndVerifyApk(
        release: AppReleaseInfo,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): ApkDownloadResult = withContext(Dispatchers.IO) {
        val downloadUrl = release.apkDownloadUrl ?: AppUpdateConfig.DIRECT_DOWNLOAD_URL
        val updatesDir = File(context.cacheDir, AppUpdateConfig.UPDATES_CACHE_SUBDIR).apply { mkdirs() }
        // Remove any stale APK before starting a new download
        cleanupUpdatesDir()
        updatesDir.mkdirs()

        val tempFile = File(updatesDir, "${AppUpdateConfig.ASSET_NAME}.part")
        val targetFile = File(updatesDir, AppUpdateConfig.ASSET_NAME)

        try {
            val request = Request.Builder()
                .url(downloadUrl)
                .header("User-Agent", "KS-Music/${BuildConfig.VERSION_NAME}")
                .build()

            OkHttpNewPipeDownloader.sharedClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext ApkDownloadResult.Error(
                        if (response.code == 404) {
                            "Update APK (${AppUpdateConfig.ASSET_NAME}) was not found in this release."
                        } else {
                            "Update download failed (HTTP ${response.code})."
                        }
                    )
                }
                val body = response.body
                    ?: return@withContext ApkDownloadResult.Error("Update download returned empty data.")
                val totalBytes = body.contentLength().takeIf { it > 0L } ?: release.apkSizeBytes
                val digest = MessageDigest.getInstance("SHA-256")
                var downloaded = 0L
                var lastReportMs = 0L

                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastReportMs >= 80L || (totalBytes > 0L && downloaded >= totalBytes)) {
                                lastReportMs = now
                                onProgress(downloaded, totalBytes)
                            }
                        }
                        output.flush()
                    }
                }

                if (downloaded <= 0L) {
                    tempFile.delete()
                    return@withContext ApkDownloadResult.Error("Downloaded update file was empty.")
                }

                val computedHex = digest.digest().joinToString("") { "%02x".format(it) }
                if (!AppVersionComparator.verifySha256Digest(computedHex, release.apkDigest)) {
                    tempFile.delete()
                    return@withContext ApkDownloadResult.Error(
                        "Update file verification failed (SHA-256 mismatch). Try downloading from GitHub."
                    )
                }

                if (targetFile.exists()) targetFile.delete()
                if (!tempFile.renameTo(targetFile)) {
                    tempFile.copyTo(targetFile, overwrite = true)
                    tempFile.delete()
                }
                onProgress(downloaded, totalBytes.coerceAtLeast(downloaded))
                ApkDownloadResult.Success(targetFile)
            }
        } catch (ce: kotlinx.coroutines.CancellationException) {
            tempFile.delete()
            targetFile.delete()
            throw ce
        } catch (_: IOException) {
            tempFile.delete()
            targetFile.delete()
            ApkDownloadResult.Error("Download interrupted. Check your connection and try again.")
        } catch (_: Exception) {
            tempFile.delete()
            targetFile.delete()
            ApkDownloadResult.Error("Couldn't download the update APK.")
        }
    }

    fun cleanupUpdatesDir() {
        runCatching {
            val updatesDir = File(context.cacheDir, AppUpdateConfig.UPDATES_CACHE_SUBDIR)
            if (updatesDir.exists()) {
                updatesDir.listFiles()?.forEach { file ->
                    runCatching { file.delete() }
                }
            }
        }
    }

    internal fun parseReleaseJson(jsonText: String): AppReleaseInfo? {
        return runCatching {
            val root = JSONObject(jsonText)
            val tag = root.optString("tag_name", "").trim()
            if (tag.isBlank()) return null
            val normalized = AppVersionComparator.normalizeTag(tag)
            val name = root.optString("name", "").trim().ifBlank { "KS Music $tag" }
            val body = root.optString("body", "").trim()
                .ifBlank { "Bug fixes, performance improvements, and stability updates." }
            val htmlUrl = root.optString("html_url", AppUpdateConfig.REPO_URL)
                .ifBlank { AppUpdateConfig.REPO_URL }

            var apkUrl: String? = null
            var apkSize = 0L
            var apkDigest: String? = null

            val assets = root.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val assetName = asset.optString("name", "")
                    if (assetName.equals(AppUpdateConfig.ASSET_NAME, ignoreCase = true)) {
                        apkUrl = asset.optString("browser_download_url", "").takeIf { it.isNotBlank() }
                        apkSize = asset.optLong("size", 0L)
                        apkDigest = asset.optString("digest", "").takeIf { it.isNotBlank() && it != "null" }
                        break
                    }
                }
            }

            AppReleaseInfo(
                tagName = tag,
                normalizedVersion = normalized,
                releaseName = name,
                releaseNotes = body,
                htmlUrl = htmlUrl,
                apkDownloadUrl = apkUrl,
                apkSizeBytes = apkSize,
                apkDigest = apkDigest
            )
        }.getOrNull()
    }
}
