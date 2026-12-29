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
package com.hippo.ehviewer.ui

import android.app.Activity
import android.content.DialogInterface
import android.content.Intent
import androidx.core.content.ContextCompat
import com.hippo.app.EditTextCheckBoxDialogBuilder
import com.hippo.app.ListCheckBoxDialogBuilder
import com.hippo.ehviewer.EhApplication.Companion.application
import com.hippo.ehviewer.EhApplication.Companion.favouriteStatusRouter
import com.hippo.ehviewer.EhDB
import com.hippo.ehviewer.R
import com.hippo.ehviewer.Settings
import com.hippo.ehviewer.client.EhClient
import com.hippo.ehviewer.client.EhRequest
import com.hippo.ehviewer.client.data.GalleryInfo
import com.hippo.ehviewer.download.DownloadManager
import com.hippo.ehviewer.download.DownloadService
import com.hippo.ehviewer.ui.scene.BaseScene
import com.hippo.unifile.UniFile
import com.hippo.util.isAtLeastT
import com.hippo.util.withUIContext
import com.hippo.yorozuya.collect.LongList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

object CommonOperations {
    @OptIn(ExperimentalCoroutinesApi::class)
    private val dbScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private fun doAddToFavorites(
        activity: Activity,
        galleryInfo: GalleryInfo,
        slot: Int,
        note: String,
        listener: EhClient.Callback<Unit>,
    ) {
        EhRequest().apply {
            setMethod(EhClient.METHOD_ADD_FAVORITES)
            setArgs(galleryInfo.gid, galleryInfo.token, slot, note)
            setCallback(listener)
        }.enqueue(activity)
    }

    private fun doAddToFavorites(
        activity: Activity,
        galleryInfo: GalleryInfo,
        slot: Int,
        listener: EhClient.Callback<Unit>,
        foreEdit: Boolean,
    ) {
        when (slot) {
            -1 -> {
                dbScope.launch {
                    EhDB.putLocalFavorites(galleryInfo)
                    withUIContext { listener.onSuccess(Unit) }
                }
            }
            in 0..9 -> {
                if (!foreEdit && Settings.neverAddFavNotes) {
                    doAddToFavorites(activity, galleryInfo, slot, "", listener)
                } else {
                    val builder = EditTextCheckBoxDialogBuilder(
                        activity,
                        null,
                        activity.getString(R.string.favorite_note),
                        activity.getString(R.string.favorite_note_never_show),
                        Settings.neverAddFavNotes,
                    ).apply {
                        setTitle(R.string.add_favorite_note_dialog_title)
                        setPositiveButton(android.R.string.ok, null)
                    }
                    val dialog = builder.show()
                    dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                        val text = builder.text.trim()
                        Settings.putNeverAddFavNotes(builder.isChecked)
                        dialog.dismiss()
                        doAddToFavorites(activity, galleryInfo, slot, text, listener)
                    }
                    dialog.setOnCancelListener { listener.onCancel() }
                }
            }
            else -> listener.onFailure(Exception()) // TODO Add text
        }
    }

    fun addToFavorites(
        activity: Activity,
        galleryInfo: GalleryInfo,
        listener: EhClient.Callback<Unit>,
        foreSelect: Boolean = false,
    ) {
        val slot = Settings.defaultFavSlot
        val items = buildList {
            add(activity.getString(R.string.local_favorites))
            addAll(Settings.favCat)
        }
        if (!foreSelect && slot in -1..9) {
            val newFavoriteName = items.getOrNull(slot + 1)?.takeIf { slot >= 0 }
            doAddToFavorites(
                activity,
                galleryInfo,
                slot,
                DelegateFavoriteCallback(listener, galleryInfo, newFavoriteName, slot),
                false,
            )
        } else {
            ListCheckBoxDialogBuilder(
                activity,
                items,
                { builder, _, position ->
                    val selectedSlot = position - 1
                    val newFavoriteName = items.getOrNull(position)?.takeIf { selectedSlot in 0..9 }
                    doAddToFavorites(
                        activity,
                        galleryInfo,
                        selectedSlot,
                        DelegateFavoriteCallback(listener, galleryInfo, newFavoriteName, selectedSlot),
                        foreSelect,
                    )
                    Settings.putDefaultFavSlot(
                        if (builder.isChecked) selectedSlot else Settings.INVALID_DEFAULT_FAV_SLOT,
                    )
                },
                activity.getString(R.string.remember_favorite_collection),
                slot != Settings.INVALID_DEFAULT_FAV_SLOT,
            )
                .setTitle(R.string.add_favorites_dialog_title)
                .setOnCancelListener { listener.onCancel() }
                .show()
        }
    }

    fun removeFromFavorites(
        activity: Activity?,
        galleryInfo: GalleryInfo,
        listener: EhClient.Callback<Unit>,
        isLocal: Boolean = false,
    ) {
        if (isLocal) {
            dbScope.launch {
                EhDB.removeLocalFavorites(galleryInfo.gid)
                EhDB.updateHistoryFavSlot(galleryInfo.gid, -2)
                withUIContext { listener.onSuccess(Unit) }
            }
        } else if (activity != null) {
            dbScope.launch { EhDB.removeLocalFavorites(galleryInfo.gid) }
            EhRequest().apply {
                setMethod(EhClient.METHOD_ADD_FAVORITES)
                setArgs(galleryInfo.gid, galleryInfo.token, -1, "")
                setCallback(DelegateFavoriteCallback(listener, galleryInfo, null, -2))
            }.enqueue(activity)
        } else {
            dbScope.launch { EhDB.removeLocalFavorites(galleryInfo.gid) }
            listener.onFailure(IllegalStateException("Activity is detached"))
        }
    }

    fun startDownload(activity: MainActivity, galleryInfo: GalleryInfo, forceDefault: Boolean) {
        startDownload(activity, listOf(galleryInfo), forceDefault)
    }

    fun startDownload(
        activity: MainActivity,
        galleryInfos: List<GalleryInfo>,
        forceDefault: Boolean,
    ) {
        if (isAtLeastT) {
            application.topActivity?.checkAndRequestNotificationPermission()
        }
        doStartDownload(activity, galleryInfos, forceDefault)
    }

    private fun doStartDownload(
        activity: MainActivity,
        galleryInfos: List<GalleryInfo>,
        forceDefault: Boolean,
    ) {
        val (existing, toAdd) = galleryInfos.partition { DownloadManager.containDownloadInfo(it.gid) }
        if (existing.isNotEmpty()) {
            val toStart = LongList(existing.mapTo(mutableListOf()) { it.gid })
            val intent = Intent(activity, DownloadService::class.java).apply {
                action = DownloadService.ACTION_START_RANGE
                putExtra(DownloadService.KEY_GID_LIST, toStart)
            }
            ContextCompat.startForegroundService(activity, intent)
        }
        if (toAdd.isEmpty()) {
            activity.showTip(R.string.added_to_download_list, BaseScene.LENGTH_SHORT)
            return
        }

        fun enqueueDownloads(label: String?) {
            for (gi in toAdd) {
                val intent = Intent(activity, DownloadService::class.java).apply {
                    action = DownloadService.ACTION_START
                    putExtra(DownloadService.KEY_LABEL, label)
                    putExtra(DownloadService.KEY_GALLERY_INFO, gi)
                }
                ContextCompat.startForegroundService(activity, intent)
            }
            activity.showTip(R.string.added_to_download_list, BaseScene.LENGTH_SHORT)
        }

        var justStart = forceDefault
        var label: String? = null
        // Get default download label
        if (!justStart && Settings.hasDefaultDownloadLabel) {
            label = Settings.defaultDownloadLabel
            justStart = label == null || DownloadManager.containLabel(label)
        }
        // If there is no other label, just use null label
        if (!justStart && DownloadManager.labelList.isEmpty()) {
            justStart = true
            label = null
        }
        if (justStart) {
            enqueueDownloads(label)
        } else {
            val items = buildList {
                add(activity.getString(R.string.default_download_label_name))
                addAll(DownloadManager.labelList.mapNotNull { it.label })
            }
            ListCheckBoxDialogBuilder(
                activity,
                items,
                { builder, _, position ->
                    val selectedLabel = items[position].takeIf {
                        position != 0 && DownloadManager.containLabel(it)
                    }
                    // Save settings
                    if (builder.isChecked) {
                        Settings.putHasDefaultDownloadLabel(true)
                        Settings.putDefaultDownloadLabel(selectedLabel)
                    } else {
                        Settings.putHasDefaultDownloadLabel(false)
                    }
                    enqueueDownloads(selectedLabel)
                },
                activity.getString(R.string.remember_download_label),
                false,
            )
                .setTitle(R.string.download)
                .show()
        }
    }

    private class DelegateFavoriteCallback(
        private val delegate: EhClient.Callback<Unit>,
        private val info: GalleryInfo,
        private val newFavoriteName: String?,
        private val slot: Int,
    ) : EhClient.Callback<Unit> by delegate {
        override fun onSuccess(result: Unit) {
            dbScope.launch { EhDB.updateHistoryFavSlot(info.gid, slot) }
            info.favoriteName = newFavoriteName
            info.favoriteSlot = slot
            delegate.onSuccess(result)
            favouriteStatusRouter.modifyFavourites(info.gid, slot)
        }
    }
}

private fun removeNoMediaFile(downloadDir: UniFile) {
    downloadDir.subFile(".nomedia")?.delete()
}

private fun ensureNoMediaFile(downloadDir: UniFile) {
    downloadDir.createFile(".nomedia")
}

private val noMediaMutex = Mutex()

suspend fun keepNoMediaFileStatus() {
    noMediaMutex.withLock {
        val downloadLocation = Settings.downloadLocation ?: return
        if (Settings.mediaScan) {
            removeNoMediaFile(downloadLocation)
        } else {
            ensureNoMediaFile(downloadLocation)
        }
    }
}
