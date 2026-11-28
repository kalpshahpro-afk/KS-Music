package com.example

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import coil.size.Precision
import com.example.util.DebugMonitors
import com.example.util.PerfTracer

/**
 * Lightweight Application class implementing Coil's [ImageLoaderFactory].
 * Zero heavy work (no Room, DataStore, or NewPipe initialization) runs in [onCreate].
 */
class KsMusicApplication : Application(), ImageLoaderFactory {

    override fun onCreate() {
        super.onCreate()
        DebugMonitors.enableStrictMode()
        PerfTracer.markProcessStart()
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.18)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("coil_artwork_cache"))
                    .maxSizeBytes(48L * 1024L * 1024L) // 48 MB cap for album/YT thumbnails
                    .build()
            }
            .allowHardware(true)
            .precision(Precision.INEXACT)
            .crossfade(120)
            .respectCacheHeaders(false)
            .build()
    }
}
