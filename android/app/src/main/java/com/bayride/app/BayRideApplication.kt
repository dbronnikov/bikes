package com.bayride.app

import android.app.Application
import android.util.Log
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import org.maplibre.android.MapLibre
import org.maplibre.android.module.http.HttpRequestUtil
import java.util.concurrent.TimeUnit

class BayRideApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        try {
            MapLibre.getInstance(this)
            val dispatcher = Dispatcher().apply {
                maxRequests = 64
                maxRequestsPerHost = 16
            }
            val mapLibreClient = OkHttpClient.Builder()
                .dispatcher(dispatcher)
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .addInterceptor { chain ->
                    val req = chain.request().newBuilder()
                        .header("User-Agent", "BayRideAndroid/1.0 (+https://bayride.app)")
                        .build()
                    chain.proceed(req)
                }
                .build()
            HttpRequestUtil.setOkHttpClient(mapLibreClient)
        } catch (t: Throwable) {
            Log.w(TAG, "MapLibre initialization skipped or failed", t)
        }
    }

    companion object {
        private const val TAG = "BayRideApplication"
    }
}
