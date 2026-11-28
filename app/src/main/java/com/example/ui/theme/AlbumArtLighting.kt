package com.example.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import com.example.R
import com.example.data.TrackEntity
import com.example.ytmusic.OkHttpNewPipeDownloader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap

@Immutable
data class DynamicAccentPalette(
    val primaryGlow: Color = StudioIceBlue,
    val secondaryGlow: Color = StudioDeepBlueGlow,
    val specularHighlight: Color = StudioSpecularFrost
)

object AlbumArtLightingExtractor {

    private const val MAX_PALETTE_EDGE_PX = 128
    private const val MAX_CACHE_ENTRIES = 200

    private data class CachedEntry(
        val artSignature: String,
        val palette: DynamicAccentPalette
    )

    private val paletteCache = ConcurrentHashMap<Long, CachedEntry>()

    fun resolveDrawableResId(artworkResName: String?): Int? = when (artworkResName) {
        "img_art_echoes" -> R.drawable.img_art_echoes
        "img_art_subterranean" -> R.drawable.img_art_subterranean
        "img_art_velvet_brass" -> R.drawable.img_art_velvet_brass
        "img_art_nocturne_strings" -> R.drawable.img_art_nocturne_strings
        else -> null
    }

    suspend fun extractPaletteForTrack(
        context: Context,
        track: TrackEntity?
    ): DynamicAccentPalette {
        if (track == null) return DynamicAccentPalette()

        val signature = "${track.artworkResName.orEmpty()}|${track.artworkPath.orEmpty()}|${track.thumbnailUrl.orEmpty()}"
        paletteCache[track.id]?.let { cached ->
            if (cached.artSignature == signature) return cached.palette
        }

        val bitmap: Bitmap? = withContext(Dispatchers.IO) {
            try {
                val resId = resolveDrawableResId(track.artworkResName)
                when {
                    resId != null -> decodeDownscaledResource(context, resId, MAX_PALETTE_EDGE_PX)
                    !track.artworkPath.isNullOrBlank() -> decodeDownscaledFile(track.artworkPath, MAX_PALETTE_EDGE_PX)
                    !track.thumbnailUrl.isNullOrBlank() -> {
                        val req = Request.Builder()
                            .url(track.thumbnailUrl)
                            .header("User-Agent", OkHttpNewPipeDownloader.USER_AGENT)
                            .build()
                        OkHttpNewPipeDownloader.sharedClient.newCall(req).execute().use { resp ->
                            if (!resp.isSuccessful) null
                            else {
                                val bytes = resp.body?.bytes() ?: return@use null
                                decodeDownscaledBytes(bytes, MAX_PALETTE_EDGE_PX)
                            }
                        }
                    }
                    else -> null
                }
            } catch (_: Exception) {
                null
            }
        }

        if (bitmap == null) return DynamicAccentPalette()

        val extracted = withContext(Dispatchers.Default) {
            try {
                val palette = Palette.from(bitmap)
                    .resizeBitmapArea(MAX_PALETTE_EDGE_PX * MAX_PALETTE_EDGE_PX)
                    .maximumColorCount(12)
                    .generate()
                val rawPrimary = palette.lightVibrantSwatch?.rgb
                    ?: palette.vibrantSwatch?.rgb
                    ?: palette.dominantSwatch?.rgb
                    ?: StudioIceBlue.toArgb()

                val rawSecondary = palette.darkVibrantSwatch?.rgb
                    ?: palette.mutedSwatch?.rgb
                    ?: palette.dominantSwatch?.rgb
                    ?: StudioDeepBlueGlow.toArgb()

                val primaryGlow = normalizeForDarkStudioGlow(rawPrimary, minL = 0.56f, maxL = 0.76f)
                val secondaryGlow = normalizeForDarkStudioGlow(rawSecondary, minL = 0.28f, maxL = 0.46f)
                val specular = normalizeForDarkStudioGlow(rawPrimary, minL = 0.78f, maxL = 0.90f)

                DynamicAccentPalette(
                    primaryGlow = primaryGlow,
                    secondaryGlow = secondaryGlow,
                    specularHighlight = specular
                )
            } finally {
                bitmap.recycle()
            }
        }

        if (paletteCache.size >= MAX_CACHE_ENTRIES) {
            paletteCache.clear()
        }
        paletteCache[track.id] = CachedEntry(signature, extracted)
        return extracted
    }

    private fun computeSampleSize(outW: Int, outH: Int, maxEdge: Int): Int {
        var sample = 1
        var w = outW
        var h = outH
        while (w / 2 >= maxEdge || h / 2 >= maxEdge) {
            w /= 2
            h /= 2
            sample *= 2
        }
        return sample.coerceAtLeast(1)
    }

    private fun clampBitmapEdge(bitmap: Bitmap?, maxEdge: Int): Bitmap? {
        if (bitmap == null) return null
        val largest = maxOf(bitmap.width, bitmap.height)
        if (largest <= maxEdge) return bitmap
        val scale = maxEdge.toFloat() / largest.toFloat()
        val targetW = (bitmap.width * scale).toInt().coerceAtLeast(1)
        val targetH = (bitmap.height * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true).also {
            if (it != bitmap) bitmap.recycle()
        }
    }

    private fun decodeDownscaledResource(context: Context, resId: Int, maxEdge: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeResource(context.resources, resId, bounds)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, maxEdge)
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return clampBitmapEdge(BitmapFactory.decodeResource(context.resources, resId, opts), maxEdge)
    }

    private fun decodeDownscaledFile(path: String, maxEdge: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, maxEdge)
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return clampBitmapEdge(BitmapFactory.decodeFile(path, opts), maxEdge)
    }

    private fun decodeDownscaledBytes(bytes: ByteArray, maxEdge: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, maxEdge)
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return clampBitmapEdge(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts), maxEdge)
    }

    private fun normalizeForDarkStudioGlow(argb: Int, minL: Float, maxL: Float): Color {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(argb, hsl)
        hsl[1] = hsl[1].coerceIn(0.32f, 0.78f)
        hsl[2] = hsl[2].coerceIn(minL, maxL)
        return Color(ColorUtils.HSLToColor(hsl))
    }
}
