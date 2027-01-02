/*
 * Copyright 2016 Hippo Seven
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.hippo.ehviewer

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.os.StrictMode
import android.text.method.LinkMovementMethod
import android.util.Log
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatDelegate
import androidx.collection.LruCache
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.network.ConnectivityChecker
import coil3.network.NetworkFetcher
import coil3.network.okhttp.asNetworkClient
import coil3.request.crossfade
import coil3.serviceLoaderEnabled
import coil3.util.DebugLogger
import com.hippo.ehviewer.client.EhCookieStore
import com.hippo.ehviewer.client.EhEngine
import com.hippo.ehviewer.client.EhTagDatabase
import com.hippo.ehviewer.client.data.GalleryDetail
import com.hippo.ehviewer.coil.AnimatedWebPDecoder
import com.hippo.ehviewer.coil.DownloadThumbInterceptor
import com.hippo.ehviewer.coil.MergeInterceptor
import com.hippo.ehviewer.dao.buildMainDB
import com.hippo.ehviewer.download.DownloadManager
import com.hippo.ehviewer.ui.EhActivity
import com.hippo.ehviewer.ui.dialog.keepNoMediaFileStatus
import com.hippo.ehviewer.widget.SearchDatabase
import com.hippo.network.interceptor.CloudflareInterceptor
import com.hippo.scene.SceneApplication
import com.hippo.util.ReadableTime
import com.hippo.util.isAtLeastO
import com.hippo.util.isAtLeastP
import com.hippo.util.launchIO
import com.hippo.util.loadHtml
import com.hippo.yorozuya.FileUtils
import com.hippo.yorozuya.IntIdGenerator
import java.security.KeyStore
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import kotlinx.coroutines.DelicateCoroutinesApi
import okhttp3.Cache
import okhttp3.OkHttpClient
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import org.conscrypt.Conscrypt

class EhApplication :
    SceneApplication(),
    SingletonImageLoader.Factory {
    private val idGenerator = IntIdGenerator()
    private val globalStuffMap = HashMap<Int, Any>()
    private val activityList = ArrayList<Activity>()
    val topActivity: EhActivity?
        get() = activityList.lastOrNull() as? EhActivity

    fun recreateAllActivity() {
        activityList.forEach(Activity::recreate)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // A change of the system configuration resets the resources to the system language
        AppLocale.apply(this)
    }

    @OptIn(DelicateCoroutinesApi::class)
    override fun onCreate() {
        application = this
        val handler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                if (Settings.saveCrashLog) {
                    Crash.saveCrashLog(e)
                }
            } catch (_: Throwable) {
            }
            handler?.uncaughtException(t, e)
        }
        super.onCreate()
        System.loadLibrary("ehviewer")
        Settings.initialize()
        AppLocale.apply(this)
        ReadableTime.initialize(this)
        AppConfig.initialize(this)
        AppCompatDelegate.setDefaultNightMode(Settings.theme)

        launchIO {
            launchIO {
                nonCacheOkHttpClient
            }
            launchIO {
                EhTagDatabase.read()
            }
            launchIO {
                ehDatabase
            }
            launchIO {
                DownloadManager.isIdle
            }
            launchIO {
                cleanupDownload()
            }
            launchIO {
                theDawnOfNewDay()
            }
        }
        idGenerator.resetTo(Settings.getInt(KEY_GLOBAL_STUFF_NEXT_ID, 0))
        if (BuildConfig.DEBUG) {
            StrictMode.enableDefaults()
        }
    }

    private suspend fun cleanupDownload() {
        runCatching {
            keepNoMediaFileStatus()
        }.onFailure {
            Log.e(TAG, "Error", it)
        }
        runCatching {
            clearTempDir()
        }.onFailure {
            Log.e(TAG, "Error", it)
        }
    }

    private suspend fun theDawnOfNewDay() {
        runCatching {
            if (Settings.requestNews && EhCookieStore.hasSignedIn()) {
                EhEngine.getNews(true)?.let { showEventPane(it) }
            }
        }.onFailure {
            Log.e(TAG, "Error", it)
        }
    }

    fun showEventPane(html: String) {
        if (Settings.hideHvEvents && html.contains("You have encountered a monster!")) {
            return
        }
        val activity = topActivity
        activity?.runOnUiThread {
            val dialog = AlertDialog.Builder(activity)
                .setMessage(loadHtml(html))
                .setPositiveButton(android.R.string.ok, null)
                .create()
            dialog.setOnShowListener {
                val messageView = dialog.findViewById<View>(android.R.id.message)
                if (messageView is TextView) {
                    messageView.movementMethod = LinkMovementMethod.getInstance()
                }
            }
            try {
                dialog.show()
            } catch (_: Throwable) {
                // ignore
            }
        }
    }

    private fun clearTempDir() {
        listOfNotNull(AppConfig.tempDir, AppConfig.externalTempDir)
            .forEach(FileUtils::deleteContent)
    }

    fun putGlobalStuff(o: Any): Int {
        val id = idGenerator.nextId()
        globalStuffMap[id] = o
        Settings.putInt(KEY_GLOBAL_STUFF_NEXT_ID, idGenerator.nextId())
        return id
    }

    fun containGlobalStuff(id: Int): Boolean = id in globalStuffMap

    fun removeGlobalStuff(id: Int): Any? = globalStuffMap.remove(id)

    fun removeGlobalStuff(o: Any) {
        globalStuffMap.values.removeAll(setOf(o))
    }

    fun registerActivity(activity: Activity) {
        activityList.add(activity)
    }

    fun unregisterActivity(activity: Activity) {
        activityList.remove(activity)
    }

    override fun newImageLoader(context: Context) = ImageLoader.Builder(context).apply {
        serviceLoaderEnabled(false)
        components {
            if (isAtLeastP) {
                add(AnimatedImageDecoder.Factory(false))
            } else {
                add(AnimatedWebPDecoder.Factory)
                add(GifDecoder.Factory())
            }
            add(
                NetworkFetcher.Factory(
                    networkClient = { coilOkHttpClient.asNetworkClient() },
                    connectivityChecker = { ConnectivityChecker.ONLINE },
                ),
            )
            add(MergeInterceptor)
            add(DownloadThumbInterceptor)
        }
        crossfade(300)
        diskCache(thumbCache)
        if (BuildConfig.DEBUG) logger(DebugLogger())
    }.build()

    companion object {
        private val TAG = EhApplication::class.java.simpleName
        private const val KEY_GLOBAL_STUFF_NEXT_ID = "global_stuff_next_id"

        lateinit var application: EhApplication
            private set

        val cacheDir by lazy { application.cacheDir.toOkioPath() }

        val ehProxySelector by lazy { EhProxySelector() }

        val nonCacheOkHttpClient by lazy {
            OkHttpClient.Builder().apply {
                if (!isAtLeastO) {
                    // Android 7's TLS provider can reject the site's P-384 leaf before checking trust.
                    val trustManager = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).run {
                        init(null as KeyStore?)
                        trustManagers.filterIsInstance<X509TrustManager>().single()
                    }
                    val tls = SSLContext.getInstance("TLS", Conscrypt.newProvider())
                    tls.init(null, arrayOf(trustManager), null)
                    sslSocketFactory(tls.socketFactory, trustManager)
                }
                cookieJar(EhCookieStore)
                addInterceptor(EhCookieStore)
                proxySelector(ehProxySelector)
                addInterceptor(CloudflareInterceptor(application))
            }.build()
        }

        val noRedirectOkHttpClient by lazy {
            nonCacheOkHttpClient.newBuilder()
                .followRedirects(false)
                .build()
        }

        val coilOkHttpClient by lazy {
            nonCacheOkHttpClient.newBuilder()
                .addInterceptor { chain ->
                    val request = chain.request()
                    val newRequest = request.newBuilder()
                        .header("User-Agent", Settings.userAgent)
                        .build()
                    chain.proceed(newRequest)
                }
                .build()
        }

        // Never use this okhttp client to download large blobs!!!
        val okHttpClient by lazy {
            nonCacheOkHttpClient.newBuilder()
                .cache(Cache(FileSystem.SYSTEM, cacheDir / "http_cache", 20 * 1024 * 1024))
                .build()
        }

        val galleryDetailCache by lazy {
            LruCache<Long, GalleryDetail>(25).also {
                favouriteStatusRouter.addListener { gid, slot ->
                    it[gid]?.favoriteSlot = slot
                }
            }
        }

        val favouriteStatusRouter by lazy { FavouriteStatusRouter() }

        val ehDatabase by lazy { buildMainDB(application) }

        val searchDatabase by lazy { SearchDatabase.open(application) }

        val thumbCache by lazy {
            DiskCache.Builder()
                .directory(cacheDir / "thumb")
                .maxSizeBytes((Settings.readCacheSize / 5).coerceIn(64, 1024).toLong() * 1024 * 1024)
                .build()
        }

        val imageCache by lazy {
            DiskCache.Builder()
                .directory(cacheDir / "image")
                .maxSizeBytes((Settings.readCacheSize / 5 * 4).coerceIn(256, 4096).toLong() * 1024 * 1024)
                .build()
        }
    }
}
