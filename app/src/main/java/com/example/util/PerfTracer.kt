package com.example.util

import android.os.SystemClock
import android.util.Log
import com.example.BuildConfig
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Lightweight, zero-overhead-in-release debug performance tracer.
 * All logs are gated behind [BuildConfig.DEBUG] and tagged "KSPerf".
 */
object PerfTracer {
    private const val TAG = "KSPerf"

    private val processStartMs = AtomicLong(SystemClock.elapsedRealtime())
    private val activityCreateMs = AtomicLong(0L)
    private val firstFrameLogged = AtomicBoolean(false)

    private val libraryLoadStartMs = AtomicLong(0L)
    private val libraryLoadLogged = AtomicBoolean(false)

    private val trackTapStartMs = AtomicLong(0L)
    private val pendingTrackId = AtomicReference<String?>(null)
    private val pendingTrackTitle = AtomicReference<String?>(null)

    fun markProcessStart() {
        if (!BuildConfig.DEBUG) return
        processStartMs.set(SystemClock.elapsedRealtime())
    }

    fun markActivityCreate() {
        if (!BuildConfig.DEBUG) return
        activityCreateMs.set(SystemClock.elapsedRealtime())
    }

    fun markFirstFrame() {
        if (!BuildConfig.DEBUG) return
        if (!firstFrameLogged.compareAndSet(false, true)) return
        val now = SystemClock.elapsedRealtime()
        val fromProcess = now - processStartMs.get()
        val actStart = activityCreateMs.get()
        val fromActivity = if (actStart > 0L) now - actStart else -1L
        Log.d(TAG, "cold_start_to_first_frame: total=${fromProcess}ms, activity=${fromActivity}ms")
    }

    fun markLibraryLoadStart() {
        if (!BuildConfig.DEBUG) return
        libraryLoadStartMs.compareAndSet(0L, SystemClock.elapsedRealtime())
    }

    fun markLibraryLoaded(trackCount: Int) {
        if (!BuildConfig.DEBUG) return
        if (!libraryLoadLogged.compareAndSet(false, true)) return
        val start = libraryLoadStartMs.get()
        val elapsed = if (start > 0L) SystemClock.elapsedRealtime() - start else -1L
        Log.d(TAG, "library_load: tracks=$trackCount, elapsed=${elapsed}ms")
    }

    fun markTrackTap(trackId: String, title: String) {
        if (!BuildConfig.DEBUG) return
        trackTapStartMs.set(SystemClock.elapsedRealtime())
        pendingTrackId.set(trackId)
        pendingTrackTitle.set(title)
    }

    fun markAudioStarted(trackId: String?) {
        if (!BuildConfig.DEBUG) return
        val expectedId = pendingTrackId.get() ?: return
        if (trackId != null && trackId != expectedId) return
        if (!pendingTrackId.compareAndSet(expectedId, null)) return
        val start = trackTapStartMs.getAndSet(0L)
        if (start <= 0L) return
        val elapsed = SystemClock.elapsedRealtime() - start
        val title = pendingTrackTitle.getAndSet(null).orEmpty()
        Log.d(TAG, "track_tap_to_audio_start: trackId=$expectedId title=\"$title\" elapsed=${elapsed}ms")
    }

    fun logJankyFrame(screen: String, durationMs: Double, states: String) {
        if (!BuildConfig.DEBUG) return
        Log.w(TAG, "jank_frame: screen=$screen durationMs=${"%.2f".format(durationMs)} states=[$states]")
    }
}
