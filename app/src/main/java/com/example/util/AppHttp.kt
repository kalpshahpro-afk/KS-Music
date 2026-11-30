package com.example.util

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** One shared OkHttp client / connection pool for playback streaming and album-art loading. */
object AppHttp {
    const val USER_AGENT = "KSMusic/1.0 (Android)"

    val sharedClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
}
