/*
 * Copyright 2026 Moedog
 *
 * This file is part of EhViewer
 *
 * EhViewer is free software: you can redistribute it and/or
 * modify it under the terms of the GNU General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * EhViewer is distributed in the hope that it will be useful, but
 * WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY
 * or FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with EhViewer.
 * If not, see <https://www.gnu.org/licenses/>.
 */
package com.hippo.ehviewer.ui.reader

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.hippo.ehviewer.AppLocale
import com.hippo.ehviewer.R
import com.hippo.ehviewer.client.data.GalleryInfo
import com.hippo.ehviewer.client.exception.LowSpeedException
import com.hippo.ehviewer.spider.SpiderQueen
import com.hippo.ehviewer.spider.SpiderQueen.Companion.obtainSpiderQueen
import com.hippo.ehviewer.spider.SpiderQueen.Companion.releaseSpiderQueen
import com.hippo.util.ExceptionUtils
import com.hippo.util.getParcelableExtraCompat
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Downloads original images into files the user has picked, so that a download goes on after the reader is closed.
 * Every download has its own notification showing the progress.
 */
class OriginalImageService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val tasks = ConcurrentHashMap<Int, Job>()
    private val nextTaskId = AtomicInteger(ID_TASK_BASE)
    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var notificationManager: NotificationManagerCompat
    private lateinit var channelId: String
    private var foregroundDenied = false

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    override fun onCreate() {
        super.onCreate()
        channelId = "$packageName.original_image"
        notificationManager = NotificationManagerCompat.from(this)
        notificationManager.createNotificationChannel(
            NotificationChannelCompat.Builder(channelId, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName(getString(R.string.original_image_service))
                .build(),
        )
        runCatching {
            startForeground(ID_FOREGROUND, foregroundNotification())
        }.onFailure {
            // Started from the background on Android 12+
            Log.w(TAG, "Can't start foreground, stopping service", it)
            foregroundDenied = true
            stopSelf()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
    }

    override fun onBind(intent: Intent): Nothing? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!foregroundDenied) {
            when (intent?.action) {
                ACTION_START -> startTask(intent)
                ACTION_CANCEL -> tasks[intent.getIntExtra(KEY_TASK_ID, -1)]?.cancel()
            }
        }
        if (tasks.isEmpty()) stopSelf(startId)
        return START_NOT_STICKY
    }

    private fun foregroundNotification() = NotificationCompat.Builder(this, channelId)
        .setSmallIcon(android.R.drawable.stat_sys_download)
        .setContentTitle(getString(R.string.original_image_service))
        .setOngoing(true)
        .setShowWhen(false)
        .setCategory(NotificationCompat.CATEGORY_PROGRESS)
        .build()

    private fun startTask(intent: Intent) {
        val info = intent.getParcelableExtraCompat<GalleryInfo>(KEY_GALLERY_INFO) ?: return
        val uri = intent.data ?: return
        val index = intent.getIntExtra(KEY_INDEX, -1)
        val filename = intent.getStringExtra(KEY_FILENAME) ?: return
        val id = nextTaskId.getAndIncrement()
        val job = scope.launch(start = CoroutineStart.LAZY) { download(id, info, index, uri, filename) }
        tasks[id] = job
        job.invokeOnCompletion {
            tasks.remove(id)
            // Tasks are only added on the main thread, so the check has to be made there as well
            mainHandler.post { if (tasks.isEmpty()) stopSelf() }
        }
        job.start()
    }

    private suspend fun download(id: Int, info: GalleryInfo, index: Int, uri: Uri, filename: String) {
        val cancelIntent = Intent(this, OriginalImageService::class.java)
            .setAction(ACTION_CANCEL)
            .putExtra(KEY_TASK_ID, id)
        val builder = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(filename)
            .setContentText(getString(R.string.original_image_downloading))
            .setOngoing(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .addAction(0, getString(android.R.string.cancel), PendingIntent.getService(this, id, cancelIntent, PendingIntent.FLAG_IMMUTABLE))
        notify(id, builder.setProgress(0, 0, true).build())

        var succeeded = false
        var error: String? = null
        val queen = obtainSpiderQueen(info, SpiderQueen.MODE_READ)
        try {
            if (!queen.awaitReady()) throw IOException(getString(R.string.error_reading_failed))
            val output = contentResolver.openOutputStream(uri, "w") ?: throw IOException(getString(R.string.error_cant_save_image))
            var lastNotify = TimeSource.Monotonic.markNow()
            output.use {
                queen.downloadOriginal(index, it) { total, received ->
                    if (total > 0 && lastNotify.elapsedNow() >= NOTIFY_INTERVAL) {
                        lastNotify = TimeSource.Monotonic.markNow()
                        notify(id, builder.setProgress(PROGRESS_MAX, (received * PROGRESS_MAX / total).toInt(), false).build())
                    }
                }
                // The file may be opened right after the notification, an SD card could still be missing its tail
                (it as? FileOutputStream)?.let { stream -> runCatching { stream.fd.sync() }.onFailure { Log.w(TAG, "Unable to sync original image", it) } }
            }
            succeeded = true
        } catch (e: CancellationException) {
            notificationManager.cancel(id)
            throw e
        } catch (e: Throwable) {
            ExceptionUtils.throwIfFatal(e)
            Log.e(TAG, "Error", e)
            error = if (e is LowSpeedException) getString(R.string.error_low_speed, e.speed) else ExceptionUtils.getReadableString(e)
        } finally {
            withContext(NonCancellable) {
                releaseSpiderQueen(queen, SpiderQueen.MODE_READ)
                runCatching { contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }.onFailure { Log.w(TAG, "Unable to release write permission", it) }
                // Don't leave a partial file behind
                if (!succeeded) runCatching { DocumentsContract.deleteDocument(contentResolver, uri) }.onFailure { Log.w(TAG, "Unable to delete incomplete image", it) }
            }
        }
        finish(id, filename, error)
    }

    private fun finish(id: Int, filename: String, error: String?) {
        val text = if (error == null) {
            getString(R.string.original_image_saved)
        } else {
            getString(R.string.original_image_failed, error)
        }
        val notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(if (error == null) android.R.drawable.stat_sys_download_done else R.drawable.ic_baseline_warning_24)
            .setContentTitle(filename)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setCategory(if (error == null) NotificationCompat.CATEGORY_STATUS else NotificationCompat.CATEGORY_ERROR)
            .build()
        notify(id, notification)
        // The notification permission may be missing, so the result is told in a toast as well
        mainHandler.post { Toast.makeText(applicationContext, "$filename\n$text", Toast.LENGTH_LONG).show() }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // The system limits how long a data sync service may run
        scope.cancel()
        stopSelf()
    }

    // Without the permission to post notifications the download still goes on, it just has nothing to show
    private fun notify(id: Int, notification: Notification) {
        if (!notificationManager.areNotificationsEnabled()) return
        try {
            notificationManager.notify(id, notification)
        } catch (_: SecurityException) {
        }
    }

    companion object {
        private const val TAG = "OriginalImageService"
        private const val ACTION_START = "start"
        private const val ACTION_CANCEL = "cancel"
        private const val KEY_GALLERY_INFO = "gallery_info"
        private const val KEY_INDEX = "index"
        private const val KEY_FILENAME = "filename"
        private const val KEY_TASK_ID = "task_id"
        private const val ID_FOREGROUND = 1
        private const val ID_TASK_BASE = 100
        private const val PROGRESS_MAX = 1000
        private val NOTIFY_INTERVAL = 500.milliseconds

        /** Downloads the original image of page [index] into [uri], which the app has been granted write access to. */
        fun start(context: Context, info: GalleryInfo, index: Int, uri: Uri, filename: String) {
            val intent = Intent(context, OriginalImageService::class.java)
                .setAction(ACTION_START)
                .setData(uri)
                .putExtra(KEY_GALLERY_INFO, info)
                .putExtra(KEY_INDEX, index)
                .putExtra(KEY_FILENAME, filename)
            ContextCompat.startForegroundService(context, intent)
        }
    }
}
