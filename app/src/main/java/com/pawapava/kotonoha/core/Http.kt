package com.pawapava.kotonoha.core

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** One OkHttp client for the whole app: NewPipe, captions, translation, voices and thumbnails share its pool. */
object Http {
    const val BROWSER_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:153.0) Gecko/20100101 Firefox/153.0"

    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }
}
