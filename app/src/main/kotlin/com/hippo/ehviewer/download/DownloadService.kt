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
package com.hippo.ehviewer.download

import android.Manifest
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import androidx.annotation.IntDef
import androidx.collection.LongSparseArray
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import com.hippo.ehviewer.AppLocale
import com.hippo.ehviewer.R
import com.hippo.ehviewer.client.EhUtils
import com.hippo.ehviewer.client.data.GalleryInfo
import com.hippo.ehviewer.dao.DownloadInfo
import com.hippo.ehviewer.ui.MainActivity
import com.hippo.ehviewer.ui.scene.DownloadsScene
import com.hippo.scene.StageActivity
import com.hippo.util.ReadableTime
import com.hippo.util.getParcelableExtraCompat
import com.hippo.yorozuya.FileUtils
import com.hippo.yorozuya.collect.LongList
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class DownloadService :
    Service(),
    DownloadManager.DownloadListener {
    private lateinit var notificationManager: NotificationManagerCompat
    private val downloadManager = DownloadManager
    private lateinit var downloadingBuilder: NotificationCompat.Builder
    private lateinit var downloadedBuilder: NotificationCompat.Builder
    private lateinit var error509Builder: NotificationCompat.Builder
    private lateinit var downloadingDelay: NotificationDelay
    private lateinit var downloadedDelay: NotificationDelay
    private lateinit var delay509: NotificationDelay
    private lateinit var channelId: String
    private var foregroundDenied = false

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    override fun onCreate() {
        super.onCreate()
        channelId = "$packageName.download"
        notificationManager = NotificationManagerCompat.from(this)
        notificationManager.createNotificationChannel(
            NotificationChannelCompat.Builder(
                channelId,
                NotificationManagerCompat.IMPORTANCE_LOW,
            )
                .setName(getString(R.string.download_service))
                .build(),
        )
        downloadManager.downloadListener = this
        ensureDownloadingBuilder()
        downloadingBuilder.setContentTitle(getString(R.string.download_service))
            .setContentText(null)
            .setSubText(null)
            .setProgress(0, 0, true)
        runCatching {
            startForeground(ID_DOWNLOADING, downloadingBuilder.build())
        }.onFailure {
            // Started from the background (e.g. system restart or stale notification action) on Android 12+
            Log.w(TAG, "Can't start foreground, stopping service", it)
            foregroundDenied = true
            downloadManager.downloadListener = null
            stopSelf()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        downloadManager.downloadListener = null
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (foregroundDenied) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        handleIntent(intent)
        // Sticky restarts deliver a null intent from the background, which can't start foreground
        return START_NOT_STICKY
    }

    private fun handleIntent(intent: Intent?) {
        val intent = intent ?: return checkStopSelf()
        when (intent.action) {
            ACTION_START -> {
                intent.getParcelableExtraCompat<GalleryInfo>(KEY_GALLERY_INFO)?.let {
                    downloadManager.startDownload(it, intent.getStringExtra(KEY_LABEL))
                }
            }
            ACTION_START_RANGE -> {
                intent.getParcelableExtraCompat<LongList>(KEY_GID_LIST)?.let(downloadManager::startRangeDownload)
            }
            ACTION_START_ALL -> downloadManager.startAllDownload()
            ACTION_STOP -> {
                intent.getLongExtra(KEY_GID, -1).takeIf { it != -1L }?.let(downloadManager::stopDownload)
            }
            ACTION_STOP_CURRENT -> downloadManager.stopCurrentDownload()
            ACTION_STOP_RANGE -> {
                intent.getParcelableExtraCompat<LongList>(KEY_GID_LIST)?.let(downloadManager::stopRangeDownload)
            }
            ACTION_STOP_ALL -> downloadManager.stopAllDownload()
            ACTION_DELETE -> {
                intent.getLongExtra(KEY_GID, -1).takeIf { it != -1L }?.let(downloadManager::deleteDownload)
            }
            ACTION_DELETE_RANGE -> {
                intent.getParcelableExtraCompat<LongList>(KEY_GID_LIST)?.let(downloadManager::deleteRangeDownload)
            }
            ACTION_CLEAR -> clear()
        }
        checkStopSelf()
    }

    override fun onBind(intent: Intent): IBinder = throw IllegalStateException("No bindService")

    private fun ensureDownloadingBuilder() {
        if (this::downloadingBuilder.isInitialized) {
            return
        }
        val stopAllIntent = Intent(this, DownloadService::class.java)
        stopAllIntent.action = ACTION_STOP_ALL
        val piStopAll =
            PendingIntent.getService(this, 0, stopAllIntent, PendingIntent.FLAG_IMMUTABLE)
        downloadingBuilder = NotificationCompat.Builder(applicationContext, channelId)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .setAutoCancel(false)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .addAction(
                R.drawable.v_pause_x24,
                getString(R.string.stat_download_action_stop_all),
                piStopAll,
            )
            .setShowWhen(false)
            .setChannelId(channelId)
        downloadingDelay =
            NotificationDelay(this, notificationManager, downloadingBuilder, ID_DOWNLOADING)
    }

    private fun ensureDownloadedBuilder() {
        if (this::downloadedBuilder.isInitialized) {
            return
        }
        val clearIntent = Intent(this, DownloadService::class.java)
        clearIntent.action = ACTION_CLEAR
        val piClear = PendingIntent.getService(this, 0, clearIntent, PendingIntent.FLAG_IMMUTABLE)
        val bundle = Bundle()
        bundle.putString(DownloadsScene.KEY_ACTION, DownloadsScene.ACTION_CLEAR_DOWNLOAD_SERVICE)
        val activityIntent = Intent(this, MainActivity::class.java)
        activityIntent.action = StageActivity.ACTION_START_SCENE
        activityIntent.putExtra(StageActivity.KEY_SCENE_NAME, DownloadsScene::class.java.name)
        activityIntent.putExtra(StageActivity.KEY_SCENE_ARGS, bundle)
        val piActivity = PendingIntent.getActivity(
            this@DownloadService,
            0,
            activityIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        downloadedBuilder = NotificationCompat.Builder(applicationContext, channelId)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(getString(R.string.stat_download_done_title))
            .setDeleteIntent(piClear)
            .setOngoing(false)
            .setAutoCancel(true)
            .setContentIntent(piActivity)
        downloadedDelay =
            NotificationDelay(this, notificationManager, downloadedBuilder, ID_DOWNLOADED)
    }

    private fun ensure509Builder() {
        if (this::error509Builder.isInitialized) {
            return
        }
        error509Builder = NotificationCompat.Builder(applicationContext, channelId)
            .setSmallIcon(R.drawable.ic_baseline_warning_24)
            .setContentText(getString(R.string.stat_509_alert_title))
            .setContentText(getString(R.string.stat_509_alert_text))
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(getString(R.string.stat_509_alert_text)),
            )
            .setAutoCancel(true)
            .setOngoing(false)
            .setCategory(NotificationCompat.CATEGORY_ERROR)
        delay509 = NotificationDelay(this, notificationManager, error509Builder, ID_509)
    }

    override fun onGet509() {
        downloadManager.stopAllDownload()
        ensure509Builder()
        error509Builder.setWhen(System.currentTimeMillis())
        delay509.show()
    }

    override fun onStart(info: DownloadInfo) {
        ensureDownloadingBuilder()
        val bundle = Bundle()
        bundle.putLong(DownloadsScene.KEY_GID, info.gid)
        val activityIntent = Intent(this, MainActivity::class.java)
        activityIntent.action = StageActivity.ACTION_START_SCENE
        activityIntent.putExtra(StageActivity.KEY_SCENE_NAME, DownloadsScene::class.java.name)
        activityIntent.putExtra(StageActivity.KEY_SCENE_ARGS, bundle)
        val piActivity = PendingIntent.getActivity(
            this@DownloadService,
            0,
            activityIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        downloadingBuilder.setContentTitle(EhUtils.getSuitableTitle(info))
            .setContentText(null)
            .setSubText(null)
            .setProgress(0, 0, true)
            .setContentIntent(piActivity)
        downloadingDelay.startForeground()
    }

    private fun onUpdate(info: DownloadInfo) {
        ensureDownloadingBuilder()
        var speed = info.speed
        if (speed < 0) {
            speed = 0
        }
        var text = FileUtils.humanReadableByteCount(speed, false) + "/s"
        val remaining = info.remaining
        text = if (remaining >= 0) {
            getString(
                R.string.download_speed_text_2,
                text,
                ReadableTime.getShortTimeInterval(remaining),
            )
        } else {
            getString(R.string.download_speed_text, text)
        }
        downloadingBuilder.setContentTitle(EhUtils.getSuitableTitle(info))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setSubText(if (info.total == -1 || info.finished == -1) null else info.finished.toString() + "/" + info.total)
            .setProgress(info.total, info.finished, false)
        downloadingDelay.startForeground()
    }

    override fun onDownload(info: DownloadInfo) {
        onUpdate(info)
    }

    override fun onGetPage(info: DownloadInfo) {
        onUpdate(info)
    }

    override fun onFinish(info: DownloadInfo) {
        downloadingDelay.cancel()
        ensureDownloadedBuilder()
        val finish = info.state == DownloadInfo.STATE_FINISH
        val gid = info.gid
        val index = itemStates.indexOfKey(gid)
        if (index < 0) { // Not contain
            itemStates.put(gid, finish)
            itemTitles.put(gid, EhUtils.getSuitableTitle(info))
            downloadedCount++
            if (finish) {
                finishedCount++
            } else {
                failedCount++
            }
        } else { // Contain
            val oldFinish = itemStates.valueAt(index)
            itemStates.put(gid, finish)
            itemTitles.put(gid, EhUtils.getSuitableTitle(info))
            if (oldFinish && !finish) {
                finishedCount--
                failedCount++
            } else if (!oldFinish && finish) {
                finishedCount++
                failedCount--
            }
        }
        val text: String
        val needStyle: Boolean
        if (finishedCount != 0 && failedCount == 0) {
            if (finishedCount == 1) {
                text = if (itemTitles.size() >= 1) {
                    getString(
                        R.string.stat_download_done_line_succeeded,
                        itemTitles.valueAt(0),
                    )
                } else {
                    Log.d("TAG", "WTF, itemTitles is null")
                    getString(R.string.error_unknown)
                }
                needStyle = false
            } else {
                text = getString(R.string.stat_download_done_text_succeeded, finishedCount)
                needStyle = true
            }
        } else if (finishedCount == 0 && failedCount != 0) {
            if (failedCount == 1) {
                text = if (itemTitles.size() >= 1) {
                    getString(
                        R.string.stat_download_done_line_failed,
                        itemTitles.valueAt(0),
                    )
                } else {
                    Log.d("TAG", "WTF, itemTitles is null")
                    getString(R.string.error_unknown)
                }
                needStyle = false
            } else {
                text = getString(R.string.stat_download_done_text_failed, failedCount)
                needStyle = true
            }
        } else {
            text = getString(R.string.stat_download_done_text_mix, finishedCount, failedCount)
            needStyle = true
        }
        val style: NotificationCompat.InboxStyle?
        if (needStyle) {
            style = NotificationCompat.InboxStyle()
            style.setBigContentTitle(getString(R.string.stat_download_done_title))
            val stateArray = itemStates
            var i = 0
            val n = stateArray.size()
            while (i < n) {
                val id = stateArray.keyAt(i)
                val fin = stateArray.valueAt(i)
                val title = itemTitles[id]
                if (title == null) {
                    i++
                    continue
                }
                style.addLine(
                    getString(
                        if (fin) R.string.stat_download_done_line_succeeded else R.string.stat_download_done_line_failed,
                        title,
                    ),
                )
                i++
            }
        } else {
            style = null
        }
        downloadedBuilder.setContentText(text)
            .setStyle(style)
            .setWhen(System.currentTimeMillis())
            .setNumber(downloadedCount)
        downloadedDelay.show()
        checkStopSelf()
    }

    override fun onCancel(info: DownloadInfo) {
        downloadingDelay.cancel()
        checkStopSelf()
    }

    private fun checkStopSelf() {
        if (downloadManager.isIdle) {
            ServiceCompat.stopForeground(this@DownloadService, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private class NotificationDelay(
        private val service: Service,
        private val notificationManager: NotificationManagerCompat,
        private val builder: NotificationCompat.Builder,
        private val id: Int,
    ) : Runnable {
        private var lastTime: Long = 0
        private var posted = false
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

        // false for show, true for cancel
        @Ops
        private var ops = 0

        private fun scheduleDelayed() {
            posted = true
            scope.launch {
                delay(DELAY.milliseconds)
                run()
            }
        }

        fun show() {
            if (posted) {
                ops = OPS_NOTIFY
            } else {
                val now = SystemClock.currentThreadTimeMillis()
                if (now - lastTime > DELAY) {
                    // Wait long enough, do it now
                    if (ActivityCompat.checkSelfPermission(
                            service,
                            Manifest.permission.POST_NOTIFICATIONS,
                        ) != PackageManager.PERMISSION_GRANTED
                    ) {
                        return
                    }
                    notificationManager.notify(id, builder.build())
                } else {
                    // Too quick, post delay
                    ops = OPS_NOTIFY
                    scheduleDelayed()
                }
                lastTime = now
            }
        }

        fun cancel() {
            if (posted) {
                ops = OPS_CANCEL
            } else {
                val now = SystemClock.currentThreadTimeMillis()
                if (now - lastTime > DELAY) {
                    // Wait long enough, do it now
                    notificationManager.cancel(id)
                } else {
                    // Too quick, post delay
                    ops = OPS_CANCEL
                    scheduleDelayed()
                }
            }
        }

        fun startForeground() {
            if (posted) {
                ops = OPS_START_FOREGROUND
            } else {
                val now = SystemClock.currentThreadTimeMillis()
                if (now - lastTime > DELAY) {
                    // Wait long enough, do it now
                    service.startForeground(id, builder.build())
                } else {
                    // Too quick, post delay
                    ops = OPS_START_FOREGROUND
                    scheduleDelayed()
                }
            }
        }

        override fun run() {
            posted = false
            when (ops) {
                OPS_NOTIFY -> {
                    if (ActivityCompat.checkSelfPermission(
                            service,
                            Manifest.permission.POST_NOTIFICATIONS,
                        ) != PackageManager.PERMISSION_GRANTED
                    ) {
                        return
                    }
                    notificationManager.notify(id, builder.build())
                }
                OPS_CANCEL -> notificationManager.cancel(id)
                OPS_START_FOREGROUND -> service.startForeground(id, builder.build())
            }
        }

        @IntDef(OPS_NOTIFY, OPS_CANCEL, OPS_START_FOREGROUND)
        @Retention(AnnotationRetention.SOURCE)
        private annotation class Ops
        companion object {
            private const val OPS_NOTIFY = 0
            private const val OPS_CANCEL = 1
            private const val OPS_START_FOREGROUND = 2
            private const val DELAY: Long = 1000 // 1s
        }
    }

    companion object {
        private const val TAG = "DownloadService"
        const val ACTION_START = "start"
        const val ACTION_START_RANGE = "start_range"
        const val ACTION_START_ALL = "start_all"
        const val ACTION_STOP = "stop"
        const val ACTION_STOP_RANGE = "stop_range"
        const val ACTION_STOP_CURRENT = "stop_current"
        const val ACTION_STOP_ALL = "stop_all"
        const val ACTION_DELETE = "delete"
        const val ACTION_DELETE_RANGE = "delete_range"
        const val ACTION_CLEAR = "clear"
        const val KEY_GALLERY_INFO = "gallery_info"
        const val KEY_LABEL = "label"
        const val KEY_GID = "gid"
        const val KEY_GID_LIST = "gid_list"
        private const val ID_DOWNLOADING = 1
        private const val ID_DOWNLOADED = 2
        private const val ID_509 = 3
        private val itemStates = LongSparseArray<Boolean>()
        private val itemTitles = LongSparseArray<String>()
        private var failedCount = 0
        private var finishedCount = 0
        private var downloadedCount = 0

        fun clear() {
            failedCount = 0
            finishedCount = 0
            downloadedCount = 0
            itemStates.clear()
            itemTitles.clear()
        }
    }
}
