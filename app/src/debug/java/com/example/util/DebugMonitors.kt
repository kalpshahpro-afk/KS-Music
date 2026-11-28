package com.example.util

import android.app.Activity
import android.os.Build
import android.os.StrictMode
import androidx.metrics.performance.JankStats
import androidx.metrics.performance.PerformanceMetricsState

/**
 * Debug-only runtime diagnostics:
 * - StrictMode thread + VM policies to surface main-thread disk/network IO and resource leaks.
 * - JankStats frame-timing tracker tagged with the active Compose screen via PerformanceMetricsState,
 *   forwarding janky frames through [PerfTracer.logJankyFrame].
 */
object DebugMonitors {

    fun enableStrictMode() {
        StrictMode.setThreadPolicy(
            StrictMode.ThreadPolicy.Builder()
                .detectDiskReads()
                .detectDiskWrites()
                .detectNetwork()
                .detectCustomSlowCalls()
                .penaltyLog()
                .build()
        )
        val vmBuilder = StrictMode.VmPolicy.Builder()
            .detectLeakedClosableObjects()
            .detectLeakedSqlLiteObjects()
            .detectActivityLeaks()
            .detectLeakedRegistrationObjects()
            .penaltyLog()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            vmBuilder.detectNonSdkApiUsage()
        }
        StrictMode.setVmPolicy(vmBuilder.build())
    }
}

class JankStatsController(activity: Activity) {
    private val metricsStateHolder: PerformanceMetricsState.Holder =
        PerformanceMetricsState.getHolderForHierarchy(activity.window.decorView)

    @Volatile
    private var currentScreen: String = "home"

    private val jankStats: JankStats = JankStats.createAndTrack(activity.window) { frameData ->
        if (frameData.isJank) {
            val durationMs = frameData.frameDurationUiNanos / 1_000_000.0
            val statesSummary = frameData.states.joinToString(", ") { "${it.key}=${it.value}" }
            PerfTracer.logJankyFrame(
                screen = currentScreen,
                durationMs = durationMs,
                states = statesSummary
            )
        }
    }

    fun setScreen(screenRoute: String) {
        currentScreen = screenRoute
        metricsStateHolder.state?.putState("screen", screenRoute)
    }

    fun setEnabled(enabled: Boolean) {
        jankStats.isTrackingEnabled = enabled
    }
}
