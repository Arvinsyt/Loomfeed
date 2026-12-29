package com.arvinsyt.loomfeed.core.network

import okhttp3.OkHttpClient
import okhttp3.brotli.BrotliInterceptor
import java.util.concurrent.TimeUnit

object LoomfeedHttpClientFactory {

    private const val CONNECT_TIMEOUT_SECONDS = 10L
    private const val READ_TIMEOUT_SECONDS = 15L
    private const val CALL_TIMEOUT_SECONDS = 25L

    fun userAgent(versionName: String): String =
        "Loomfeed/$versionName (Android; +https://github.com/Arvinsyt/Loomfeed)"

    fun createBaseClient(versionName: String): OkHttpClient {
        val agent = userAgent(versionName)
        return OkHttpClient.Builder()
            .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val request = chain.request().newBuilder()
                    .header("User-Agent", agent)
                    .build()
                chain.proceed(request)
            }
            .addInterceptor(BrotliInterceptor)
            .build()
    }

    /**
     * Shares connection pool and interceptors with the base client while explicitly
     * keeping OkHttp Cache unset so Coil manages disk persistence exclusively.
     */
    fun createCoilClient(baseClient: OkHttpClient): OkHttpClient =
        baseClient.newBuilder()
            .cache(null)
            .build()
}
