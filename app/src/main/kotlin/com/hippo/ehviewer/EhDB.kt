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

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.paging.PagingSource
import androidx.room.Room.databaseBuilder
import com.hippo.ehviewer.EhApplication.Companion.ehDatabase
import com.hippo.ehviewer.client.data.GalleryInfo
import com.hippo.ehviewer.dao.BasicDao
import com.hippo.ehviewer.dao.DownloadDirname
import com.hippo.ehviewer.dao.DownloadInfo
import com.hippo.ehviewer.dao.DownloadLabel
import com.hippo.ehviewer.dao.EhDatabase
import com.hippo.ehviewer.dao.Filter
import com.hippo.ehviewer.dao.HistoryInfo
import com.hippo.ehviewer.dao.LocalFavoriteInfo
import com.hippo.ehviewer.dao.ProgressInfo
import com.hippo.ehviewer.dao.QuickSearch
import com.hippo.ehviewer.download.DownloadManager
import com.hippo.unifile.UniFile
import com.hippo.util.sendTo
import com.hippo.util.withIOContext

object EhDB {
    private val TAG = EhDB::class.java.simpleName
    private val db = ehDatabase

    suspend fun getReadProgress(gid: Long): Int = db.progressDao().getPage(gid) ?: 0

    suspend fun putReadProgress(gid: Long, page: Int) {
        db.progressDao().upsert(ProgressInfo(gid, page))
    }

    suspend fun clearProgressInfo() {
        db.progressDao().deleteAll()
    }

    // Fix state
    suspend fun getAllDownloadInfo(): List<DownloadInfo> = db.downloadsDao().list().onEach {
        if (it.state == DownloadInfo.STATE_WAIT || it.state == DownloadInfo.STATE_DOWNLOAD) {
            it.state = DownloadInfo.STATE_NONE
        }
    }

    suspend fun updateDownloadInfo(downloadInfos: List<DownloadInfo>) {
        db.downloadsDao().update(downloadInfos)
    }

    suspend fun putDownloadInfo(downloadInfo: DownloadInfo) {
        db.downloadsDao().upsert(downloadInfo)
    }

    suspend fun removeDownloadInfo(downloadInfo: DownloadInfo) {
        db.downloadsDao().delete(downloadInfo)
    }

    suspend fun getAllDownloadDirname(): List<DownloadDirname> = db.downloadDirnameDao().list()

    suspend fun downloadDirname(gid: Long): String? = db.downloadDirnameDao().load(gid)?.dirname

    suspend fun putDownloadDirname(gid: Long, dirname: String?) {
        db.downloadDirnameDao().upsert(DownloadDirname(gid, dirname))
    }

    suspend fun removeDownloadDirname(gid: Long) {
        db.downloadDirnameDao().deleteByKey(gid)
    }

    suspend fun getAllDownloadLabelList(): List<DownloadLabel> = db.downloadLabelDao().list()

    suspend fun addDownloadLabel(label: String): DownloadLabel {
        val dao = db.downloadLabelDao()
        val raw = DownloadLabel().apply {
            this.label = label
            time = System.currentTimeMillis()
        }
        raw.id = dao.insert(raw)
        return raw
    }

    suspend fun addDownloadLabel(raw: DownloadLabel): DownloadLabel {
        // Reset id
        raw.id = null
        raw.id = db.downloadLabelDao().insert(raw)
        return raw
    }

    suspend fun updateDownloadLabel(raw: DownloadLabel) {
        db.downloadLabelDao().update(raw)
    }

    private fun <T> moveItemByTime(
        list: MutableList<T>,
        fromPosition: Int,
        toPosition: Int,
        getTime: (T) -> Long,
        setTime: (T, Long) -> Unit,
    ): List<T> {
        if (fromPosition == toPosition || fromPosition !in list.indices || toPosition !in list.indices) {
            return emptyList()
        }
        val oldTimes = list.map(getTime)
        val item = list.removeAt(fromPosition)
        list.add(toPosition, item)
        // Assign strictly increasing timestamps, only updating rows that actually changed
        val changed = mutableListOf<T>()
        var prevTime = Long.MIN_VALUE
        for (i in list.indices) {
            val targetTime = maxOf(oldTimes[i], if (prevTime == Long.MIN_VALUE) oldTimes[i] else prevTime + 1)
            prevTime = targetTime
            val entry = list[i]
            if (getTime(entry) != targetTime) {
                setTime(entry, targetTime)
                changed.add(entry)
            }
        }
        return changed
    }

    suspend fun moveDownloadLabel(fromPosition: Int, toPosition: Int) {
        if (fromPosition == toPosition) return
        val dao = db.downloadLabelDao()
        val list = dao.list().toMutableList()
        val changed = moveItemByTime(list, fromPosition, toPosition, DownloadLabel::time) { it, t -> it.time = t }
        if (changed.isNotEmpty()) dao.update(changed)
    }

    suspend fun removeDownloadLabel(raw: DownloadLabel) {
        db.downloadLabelDao().delete(raw)
    }

    suspend fun getAllLocalFavorites(): List<GalleryInfo> = db.localFavoritesDao().list()

    suspend fun searchLocalFavorites(query: String): List<GalleryInfo> = db.localFavoritesDao().list("%$query%")

    suspend fun removeLocalFavorites(gid: Long) {
        db.localFavoritesDao().deleteByKey(gid)
    }

    suspend fun removeLocalFavorites(gidArray: LongArray) {
        val dao = db.localFavoritesDao()
        for (gid in gidArray) {
            dao.deleteByKey(gid)
        }
    }

    suspend fun containLocalFavorites(gid: Long): Boolean = db.localFavoritesDao().contains(gid)

    suspend fun putLocalFavorites(galleryInfo: GalleryInfo) {
        val info = galleryInfo as? LocalFavoriteInfo
            ?: LocalFavoriteInfo(galleryInfo).apply {
                time = System.currentTimeMillis()
            }
        db.localFavoritesDao().insertOrIgnore(info)
    }

    suspend fun putLocalFavorites(galleryInfoList: List<GalleryInfo>) {
        for (gi in galleryInfoList) {
            putLocalFavorites(gi)
        }
    }

    suspend fun getAllQuickSearch(): List<QuickSearch> = db.quickSearchDao().list()

    suspend fun insertQuickSearch(quickSearch: QuickSearch) {
        val dao = db.quickSearchDao()
        quickSearch.id = null
        quickSearch.time = System.currentTimeMillis()
        quickSearch.id = dao.insert(quickSearch)
    }

    suspend fun importQuickSearch(quickSearchList: List<QuickSearch>) {
        val dao = db.quickSearchDao()
        quickSearchList.forEach { dao.insert(it) }
    }

    suspend fun deleteQuickSearch(quickSearch: QuickSearch?) {
        quickSearch ?: return
        db.quickSearchDao().delete(quickSearch)
    }

    suspend fun moveQuickSearch(fromPosition: Int, toPosition: Int) {
        if (fromPosition == toPosition) return
        val dao = db.quickSearchDao()
        val list = dao.list().toMutableList()
        val changed = moveItemByTime(list, fromPosition, toPosition, QuickSearch::time) { it, t -> it.time = t }
        if (changed.isNotEmpty()) dao.update(changed)
    }

    val historyLazyList: PagingSource<Int, HistoryInfo>
        get() = db.historyDao().listLazy()

    suspend fun putHistoryInfo(galleryInfo: GalleryInfo) {
        val info = galleryInfo as? HistoryInfo ?: HistoryInfo(galleryInfo)
        info.time = System.currentTimeMillis()
        db.historyDao().upsert(info)
    }

    suspend fun updateHistoryFavSlot(gid: Long, slot: Int) {
        val dao = db.historyDao()
        val info = dao.load(gid)
        if (info != null) {
            info.favoriteSlot = slot
            dao.update(info)
        }
    }

    suspend fun putHistoryInfo(historyInfoList: List<HistoryInfo>) {
        db.historyDao().insertOrIgnore(historyInfoList)
    }

    suspend fun deleteHistoryInfo(info: HistoryInfo) {
        db.historyDao().delete(info)
    }

    suspend fun clearHistoryInfo() {
        db.historyDao().deleteAll()
    }

    suspend fun getAllFilter(): List<Filter> = db.filterDao().list()

    suspend fun addFilter(filter: Filter): Boolean {
        val text = filter.text ?: return false
        val existFilter = runCatching {
            db.filterDao().load(text, filter.mode)
        }.getOrNull()
        return if (existFilter == null) {
            filter.id = null
            filter.id = db.filterDao().insert(filter)
            true
        } else {
            false
        }
    }

    suspend fun deleteFilter(filter: Filter) {
        db.filterDao().delete(filter)
    }

    suspend fun triggerFilter(filter: Filter) {
        filter.enable = filter.enable?.not() == true
        db.filterDao().update(filter)
    }

    private suspend fun <T> copyDao(from: BasicDao<T>, to: BasicDao<T>) {
        val list = from.list()
        for (item in list) to.insert(item)
    }

    suspend fun exportDB(context: Context, uri: Uri): Boolean = withIOContext {
        val ehExportName = "eh.export.db"
        runCatching {
            // Delete old export db
            context.deleteDatabase(ehExportName)
            val newDb = databaseBuilder(context, EhDatabase::class.java, ehExportName).build()
            try {
                // Copy data to an export db
                copyDao(db.downloadsDao(), newDb.downloadsDao())
                copyDao(db.downloadLabelDao(), newDb.downloadLabelDao())
                copyDao(db.downloadDirnameDao(), newDb.downloadDirnameDao())
                copyDao(db.historyDao(), newDb.historyDao())
                copyDao(db.quickSearchDao(), newDb.quickSearchDao())
                copyDao(db.localFavoritesDao(), newDb.localFavoritesDao())
                copyDao(db.progressDao(), newDb.progressDao())
                copyDao(db.filterDao(), newDb.filterDao())
            } finally {
                // Close export db so we can copy it
                newDb.close()
            }

            // Copy export db to data dir
            val dbFile = context.getDatabasePath(ehExportName)
            val destination = UniFile.fromUri(context, uri) ?: return@withIOContext false
            UniFile.fromFile(dbFile) sendTo destination
            true
        }.onFailure {
            Log.e(TAG, "Error", it)
        }.getOrDefault(false)
    }

    private inline fun importSection(name: String, block: () -> Unit) {
        runCatching(block).onFailure { Log.w(TAG, "Unable to import $name", it) }
    }

    /**
     * @return error string, null for no error
     */
    suspend fun importDB(context: Context, uri: Uri): String? = withIOContext {
        val tmpDBName = "tmp.db"
        runCatching {
            val oldDB = databaseBuilder(context, EhDatabase::class.java, tmpDBName)
                .createFromInputStream { context.contentResolver.openInputStream(uri) }
                .build()
            try {
                // Download label
                val manager = DownloadManager
                importSection("download labels") {
                    val downloadLabelList = oldDB.downloadLabelDao().list()
                    manager.addDownloadLabel(downloadLabelList)
                }
                // Downloads
                importSection("downloads") {
                    val downloadInfoList = oldDB.downloadsDao().list()
                    manager.addDownload(downloadInfoList, false)
                }
                // Download dirname
                importSection("download directories") {
                    oldDB.downloadDirnameDao().list().forEach {
                        putDownloadDirname(it.gid, it.dirname)
                    }
                }
                // History
                importSection("history") {
                    val historyInfoList = oldDB.historyDao().list()
                    putHistoryInfo(historyInfoList)
                }
                // QuickSearch
                importSection("quick searches") {
                    val quickSearchList = oldDB.quickSearchDao().list()
                    val currentQuickSearchList = db.quickSearchDao().list()
                    val importList = quickSearchList.mapNotNull { newQS ->
                        newQS.takeIf { currentQuickSearchList.none { it.name == newQS.name } }
                    }
                    importQuickSearch(importList)
                }
                // LocalFavorites
                importSection("local favorites") {
                    oldDB.localFavoritesDao().list().forEach {
                        putLocalFavorites(it)
                    }
                }
                // Progress
                importSection("reading progress") {
                    db.progressDao().insertOrIgnore(oldDB.progressDao().list())
                }
                // Filter
                importSection("filters") {
                    val filterList = oldDB.filterDao().list()
                    val currentFilterList = db.filterDao().list()
                    filterList.forEach {
                        if (it !in currentFilterList) addFilter(it)
                    }
                }
            } finally {
                oldDB.close()
                context.deleteDatabase(tmpDBName)
            }
        }.onFailure {
            Log.e(TAG, "Error", it)
            return@withIOContext context.getString(R.string.settings_advanced_import_data_cant_read)
        }
        null
    }
}
