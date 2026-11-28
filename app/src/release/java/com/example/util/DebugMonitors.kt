package com.example.util

import android.app.Activity

/**
 * Release no-op stubs so JankStats and StrictMode have zero runtime or APK footprint in release builds.
 */
object DebugMonitors {
    fun enableStrictMode() = Unit
}

class JankStatsController(@Suppress("UNUSED_PARAMETER") activity: Activity) {
    fun setScreen(@Suppress("UNUSED_PARAMETER") screenRoute: String) = Unit
    fun setEnabled(@Suppress("UNUSED_PARAMETER") enabled: Boolean) = Unit
}
