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

import android.util.Log
import android.util.SparseLongArray
import androidx.collection.LongSparseArray
import androidx.collection.keyIterator
import androidx.core.util.size
import com.hippo.ehviewer.EhDB
import com.hippo.ehviewer.client.data.GalleryInfo
import com.hippo.ehviewer.dao.DownloadInfo
import com.hippo.ehviewer.dao.DownloadLabel
import com.hippo.ehviewer.spider.SpiderDen
import com.hippo.ehviewer.spider.SpiderQueen
import com.hippo.ehviewer.spider.SpiderQueen.OnSpiderListener
import com.hippo.ehviewer.spider.readFromUniFile
import com.hippo.ehviewer.spider.saveToUniFile
import com.hippo.image.Image
import com.hippo.yorozuya.ConcurrentPool
import com.hippo.yorozuya.MathUtils
import com.hippo.yorozuya.SimpleHandler
import com.hippo.yorozuya.collect.LongList
import java.util.LinkedList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

object DownloadManager : OnSpiderListener {
    // All download info list
    private val allInfo: LinkedList<DownloadInfo>

    // All download info map
    private val allInfoByGid: LongSparseArray<DownloadInfo>

    // label and info list map, without default label info list
    private val infoListsByLabel: MutableMap<String?, LinkedList<DownloadInfo>>

    // All download dirname
    private val downloadDirnames = mutableMapOf<Long, String>()

    // All labels without default label
    private val labels: MutableList<DownloadLabel>

    // Store download info with default label
    private val defaultInfo: LinkedList<DownloadInfo>

    // Store download info wait to start
    private val waiting: LinkedList<DownloadInfo>
    private val speedReminder: SpeedReminder
    private val infoListeners = mutableListOf<DownloadInfoListener>()
    private val notifyTasks = ConcurrentPool<NotifyTask>(5)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val dbScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    internal var downloadListener: DownloadListener? = null
    private var currentTask: DownloadInfo? = null
    private var currentSpider: SpiderQueen? = null

    private fun persistAsync(block: suspend () -> Unit) {
        dbScope.launch { block() }
    }

    init {
        val (allDownloadDirname, loadedLabels, allInfoList) = runBlocking(Dispatchers.IO) {
            Triple(
                EhDB.getAllDownloadDirname(),
                EhDB.getAllDownloadLabelList().toMutableList(),
                EhDB.getAllDownloadInfo(),
            )
        }
        // Get all download dirname
        for ((gid, dirname) in allDownloadDirname) {
            if (dirname != null) {
                downloadDirnames[gid] = dirname
            }
        }

        // Get all labels
        labels = loadedLabels

        // Create list for each label
        val map = mutableMapOf<String?, LinkedList<DownloadInfo>>()
        infoListsByLabel = map
        for ((_, label1) in loadedLabels) {
            map[label1] = LinkedList()
        }

        // Create default for non tag
        defaultInfo = LinkedList()

        // Get all info
        allInfo = LinkedList(allInfoList)

        // Create all info map
        val allInfoMap = LongSparseArray<DownloadInfo>(allInfoList.size + 10)
        allInfoByGid = allInfoMap
        for (info in allInfoList) {

            // Add to all info map
            allInfoMap.put(info.gid, info)

            // Add to each label list
            val label = info.label

            var list = getInfoListForLabel(label)
            if (list == null) {
                // Can't find the label in label list
                list = LinkedList()
                map[label] = list
                if (!containLabel(label)) {
                    // Add label to DB and list
                    labels.add(runBlocking(Dispatchers.IO) { EhDB.addDownloadLabel(checkNotNull(label)) })
                }
            }
            list.add(info)
        }
        waiting = LinkedList()
        speedReminder = SpeedReminder()
        // Download listeners are registered and removed by non-null callbacks.
    }

    fun getDownloadDirname(gid: Long): String? = downloadDirnames[gid]

    fun putDownloadDirname(gid: Long, dirname: String) {
        downloadDirnames[gid] = dirname
        persistAsync { EhDB.putDownloadDirname(gid, dirname) }
    }

    fun removeDownloadDirname(gid: Long) {
        downloadDirnames.remove(gid)
        persistAsync { EhDB.removeDownloadDirname(gid) }
    }

    private fun getInfoListForLabel(label: String?): LinkedList<DownloadInfo>? = if (label == null) {
        defaultInfo
    } else {
        infoListsByLabel[label]
    }

    fun containLabel(label: String?): Boolean {
        if (label == null) {
            return false
        }
        for ((_, label1) in labels) {
            if (label == label1) {
                return true
            }
        }
        return false
    }

    fun containDownloadInfo(gid: Long): Boolean = allInfoByGid.indexOfKey(gid) >= 0

    val labelList: List<DownloadLabel>
        get() = labels
    val allDownloadInfoList: MutableList<DownloadInfo>
        get() = allInfo
    val defaultDownloadInfoList: MutableList<DownloadInfo>
        get() = defaultInfo

    fun getLabelDownloadInfoList(label: String?): MutableList<DownloadInfo>? = infoListsByLabel[label]

    fun getDownloadInfo(gid: Long): DownloadInfo? = allInfoByGid[gid]

    fun getDownloadState(gid: Long): Int {
        val info = allInfoByGid[gid]
        return info?.state ?: DownloadInfo.STATE_INVALID
    }

    fun addDownloadInfoListener(downloadInfoListener: DownloadInfoListener?) {
        if (downloadInfoListener != null) {
            infoListeners.add(downloadInfoListener)
        }
    }

    fun removeDownloadInfoListener(downloadInfoListener: DownloadInfoListener?) {
        infoListeners.remove(downloadInfoListener)
    }

    private fun ensureDownload() {
        if (currentTask != null) {
            // Only one download
            return
        }

        // Get download from wait list
        if (!waiting.isEmpty()) {
            val info = waiting.removeFirst()
            val spider = SpiderQueen.obtainSpiderQueen(info, SpiderQueen.MODE_DOWNLOAD)
            currentTask = info
            currentSpider = spider
            spider.addOnSpiderListener(this)
            info.state = DownloadInfo.STATE_DOWNLOAD
            info.speed = -1
            info.remaining = -1
            info.total = -1
            info.finished = 0
            info.downloaded = 0
            info.legacy = -1
            // Update in DB
            persistAsync { EhDB.putDownloadInfo(info) }
            // Start speed count
            speedReminder.start()
            // Notify start downloading
            downloadListener?.onStart(info)
            // Notify state update
            val list: List<DownloadInfo>? = getInfoListForLabel(info.label)
            if (list != null) {
                for (l in infoListeners) {
                    l.onUpdate(info, list)
                }
            }
        }
    }

    fun startDownload(galleryInfo: GalleryInfo, label: String?) {
        if (currentTask?.gid == galleryInfo.gid) {
            // It is current task
            return
        }

        // Check in download list
        var info = allInfoByGid[galleryInfo.gid]
        if (info != null) { // Get it in download list
            if (info.state != DownloadInfo.STATE_WAIT) {
                // Set state DownloadInfo.STATE_WAIT
                info.state = DownloadInfo.STATE_WAIT
                // Add to wait list
                waiting.add(info)
                // Update in DB
                persistAsync { EhDB.putDownloadInfo(info) }
                // Notify state update
                val list: List<DownloadInfo>? = getInfoListForLabel(info.label)
                if (list != null) {
                    for (l in infoListeners) {
                        l.onUpdate(info, list)
                    }
                }
                // Make sure download is running
                ensureDownload()
            }
        } else {
            // It is new download info
            info = DownloadInfo(galleryInfo)
            info.label = label
            info.state = DownloadInfo.STATE_WAIT
            info.time = System.currentTimeMillis()

            // Add to label download list
            val list = getInfoListForLabel(info.label)
            if (list == null) {
                Log.e(TAG, "Can't find download info list with label: $label")
                return
            }
            list.addFirst(info)

            // Add to all download list and map
            allInfo.addFirst(info)
            allInfoByGid.put(galleryInfo.gid, info)

            // Add to wait list
            waiting.add(info)

            // Save to
            persistAsync { EhDB.putDownloadInfo(info) }

            // Notify
            for (l in infoListeners) {
                l.onAdd(info, list, list.size - 1)
            }
            // Make sure download is running
            ensureDownload()

            // Add it to history
            persistAsync { EhDB.putHistoryInfo(info) }
        }
    }

    fun startRangeDownload(gidList: LongList) {
        var update = false
        for (i in 0 until gidList.size) {
            val gid = gidList[i]
            val info = allInfoByGid[gid]
            if (info == null) {
                Log.d(TAG, "Can't get download info with gid: $gid")
                continue
            }
            if (info.state == DownloadInfo.STATE_NONE || info.state == DownloadInfo.STATE_FAILED || info.state == DownloadInfo.STATE_FINISH) {
                update = true
                // Set state DownloadInfo.STATE_WAIT
                info.state = DownloadInfo.STATE_WAIT
                // Add to wait list
                waiting.add(info)
                // Update in DB
                persistAsync { EhDB.putDownloadInfo(info) }
            }
        }
        if (update) {
            // Notify Listener
            for (l in infoListeners) {
                l.onUpdateAll()
            }
            // Ensure download
            ensureDownload()
        }
    }

    fun startAllDownload() {
        var update = false
        // Start all STATE_NONE and STATE_FAILED item
        for (info in allInfo) {
            if (info.state == DownloadInfo.STATE_NONE || info.state == DownloadInfo.STATE_FAILED) {
                update = true
                // Set state DownloadInfo.STATE_WAIT
                info.state = DownloadInfo.STATE_WAIT
                // Add to wait list
                waiting.add(info)
                // Update in DB
                persistAsync { EhDB.putDownloadInfo(info) }
            }
        }
        if (update) {
            // Notify Listener
            for (l in infoListeners) {
                l.onUpdateAll()
            }
            // Ensure download
            ensureDownload()
        }
    }

    suspend fun addDownload(downloadInfoList: List<DownloadInfo>, notify: Boolean = true) {
        for (info in downloadInfoList) {
            if (containDownloadInfo(info.gid)) {
                // Contain
                return
            }

            // Ensure download state
            if (DownloadInfo.STATE_WAIT == info.state ||
                DownloadInfo.STATE_DOWNLOAD == info.state
            ) {
                info.state = DownloadInfo.STATE_NONE
            }

            // Add to label download list
            var list = getInfoListForLabel(info.label)
            if (list == null) {
                // Can't find the label in label list
                list = LinkedList()
                infoListsByLabel[info.label] = list
                if (!containLabel(info.label)) {
                    // Add label to DB and list
                    labels.add(EhDB.addDownloadLabel(checkNotNull(info.label)))
                }
            }
            list.add(info)
            // Sort
            list.sortByDateDescending()

            // Add to all download list and map
            allInfo.add(info)
            allInfoByGid.put(info.gid, info)

            // Save to
            EhDB.putDownloadInfo(info)
        }

        // Sort all download list
        allInfo.sortByDateDescending()

        // Notify
        if (notify) {
            for (l in infoListeners) {
                l.onReload()
            }
        }
    }

    suspend fun addDownloadLabel(downloadLabelList: List<DownloadLabel>) {
        for (label in downloadLabelList) {
            val labelString = label.label
            if (!containLabel(labelString)) {
                infoListsByLabel[labelString] = LinkedList()
                labels.add(EhDB.addDownloadLabel(label))
            }
        }
    }

    fun addDownload(galleryInfo: GalleryInfo, label: String?) {
        if (containDownloadInfo(galleryInfo.gid)) {
            // Contain
            return
        }

        // It is new download info
        val info = DownloadInfo(galleryInfo)
        info.label = label
        info.state = DownloadInfo.STATE_NONE
        info.time = System.currentTimeMillis()

        // Add to label download list
        val list = getInfoListForLabel(info.label)
        if (list == null) {
            Log.e(TAG, "Can't find download info list with label: $label")
            return
        }
        list.addFirst(info)

        // Add to all download list and map
        allInfo.addFirst(info)
        allInfoByGid.put(galleryInfo.gid, info)

        // Save to
        persistAsync { EhDB.putDownloadInfo(info) }

        // Notify
        for (l in infoListeners) {
            l.onAdd(info, list, list.size - 1)
        }
    }

    fun stopDownload(gid: Long) {
        val info = stopDownloadInternal(gid)
        if (info != null) {
            // Update listener
            val list: List<DownloadInfo>? = getInfoListForLabel(info.label)
            if (list != null) {
                for (l in infoListeners) {
                    l.onUpdate(info, list)
                }
            }
            // Ensure download
            ensureDownload()
        }
    }

    fun stopCurrentDownload() {
        val info = stopCurrentDownloadInternal()
        if (info != null) {
            // Update listener
            val list: List<DownloadInfo>? = getInfoListForLabel(info.label)
            if (list != null) {
                for (l in infoListeners) {
                    l.onUpdate(info, list)
                }
            }
            // Ensure download
            ensureDownload()
        }
    }

    fun stopRangeDownload(gidList: LongList) {
        stopRangeDownloadInternal(gidList)

        // Update listener
        for (l in infoListeners) {
            l.onUpdateAll()
        }

        // Ensure download
        ensureDownload()
    }

    fun stopAllDownload() {
        // Stop all in wait list
        for (info in waiting) {
            info.state = DownloadInfo.STATE_NONE
            // Update in DB
            persistAsync { EhDB.putDownloadInfo(info) }
        }
        waiting.clear()

        // Stop current
        stopCurrentDownloadInternal()

        // Notify download info listeners
        for (l in infoListeners) {
            l.onUpdateAll()
        }
    }

    fun deleteDownload(gid: Long) {
        stopDownloadInternal(gid)
        val info = allInfoByGid[gid]
        if (info != null) {
            // Remove from DB
            persistAsync { EhDB.removeDownloadInfo(info) }

            // Remove all list and map
            allInfo.remove(info)
            allInfoByGid.remove(info.gid)

            // Remove label list
            val list = getInfoListForLabel(info.label)
            if (list != null) {
                val index = list.indexOf(info)
                if (index >= 0) {
                    list.remove(info)
                    // Update listener
                    for (l in infoListeners) {
                        l.onRemove(info, list, index)
                    }
                }
            }

            // Ensure download
            ensureDownload()
        }
    }

    fun deleteRangeDownload(gidList: LongList) {
        stopRangeDownloadInternal(gidList)
        for (i in 0 until gidList.size) {
            val gid = gidList[i]
            val info = allInfoByGid[gid]
            if (info == null) {
                Log.d(TAG, "Can't get download info with gid: $gid")
                continue
            }

            // Remove from DB
            persistAsync { EhDB.removeDownloadInfo(info) }

            // Remove from all info map
            allInfo.remove(info)
            allInfoByGid.remove(info.gid)

            // Remove from label list
            val list = getInfoListForLabel(info.label)
            list?.remove(info)
        }

        // Update listener
        for (l in infoListeners) {
            l.onReload()
        }

        // Ensure download
        ensureDownload()
    }

    fun moveDownloadInMemory(fromPosition: Int, toPosition: Int) {
        if (fromPosition == toPosition || fromPosition !in allInfo.indices || toPosition !in allInfo.indices) return
        allInfo.add(toPosition, allInfo.removeAt(fromPosition))
    }

    fun moveDownloadInMemory(label: String?, fromPosition: Int, toPosition: Int) {
        val list = getInfoListForLabel(label) ?: return
        if (fromPosition == toPosition || fromPosition !in list.indices || toPosition !in list.indices) return
        list.add(toPosition, list.removeAt(fromPosition))
    }

    private fun reassignDescendingTimes(list: List<DownloadInfo>) {
        val targetTimes = list.map { it.time }.sortedDescending()
        val changed = mutableListOf<DownloadInfo>()
        var prevTime = Long.MAX_VALUE
        for (i in list.indices) {
            val targetTime = minOf(targetTimes[i], if (prevTime == Long.MAX_VALUE) targetTimes[i] else prevTime - 1)
            prevTime = targetTime
            val entry = list[i]
            if (entry.time != targetTime) {
                entry.time = targetTime
                changed.add(entry)
            }
        }
        if (changed.isNotEmpty()) {
            persistAsync { EhDB.updateDownloadInfo(changed) }
        }
    }

    fun commitMoveDownload(fromPosition: Int, toPosition: Int) {
        if (fromPosition == toPosition) return
        reassignDescendingTimes(allInfo)
        // Keep the corresponding label list in sync
        allInfo.getOrNull(toPosition)?.label?.let { getInfoListForLabel(it)?.sortByDateDescending() }
    }

    fun commitMoveDownload(label: String?, fromPosition: Int, toPosition: Int) {
        if (fromPosition == toPosition) return
        val list = getInfoListForLabel(label) ?: return
        reassignDescendingTimes(list)
        allInfo.sortByDateDescending()
    }

    suspend fun resetAllReadingProgress() = coroutineScope {
        allInfoByGid.keyIterator().forEach { gid ->
            launch {
                runCatching {
                    resetReadingProgress(gid)
                }.onFailure {
                    Log.e(TAG, "Can't write SpiderInfo", it)
                }
            }
        }
    }

    private fun resetReadingProgress(gid: Long) {
        val downloadDir = SpiderDen.getGalleryDownloadDir(gid) ?: return
        val file = downloadDir.findFile(SpiderQueen.SPIDER_INFO_FILENAME) ?: return
        val spiderInfo = readFromUniFile(file) ?: return
        spiderInfo.startPage = 0
        spiderInfo.saveToUniFile(file)
    }

    // Update in DB
    // Update listener
    // No ensureDownload
    private fun stopDownloadInternal(gid: Long): DownloadInfo? {
        // Check current task
        if (currentTask?.gid == gid) {
            // Stop current
            return stopCurrentDownloadInternal()
        }
        val iterator = waiting.iterator()
        while (iterator.hasNext()) {
            val info = iterator.next()
            if (info.gid == gid) {
                // Remove from wait list
                iterator.remove()
                // Update state
                info.state = DownloadInfo.STATE_NONE
                // Update in DB
                persistAsync { EhDB.putDownloadInfo(info) }
                return info
            }
        }
        return null
    }

    // Update in DB
    // Update downloadListener
    private fun stopCurrentDownloadInternal(): DownloadInfo? {
        val info = currentTask
        val spider = currentSpider
        // Release spider
        if (spider != null) {
            spider.removeOnSpiderListener(this@DownloadManager)
            SpiderQueen.releaseSpiderQueen(spider, SpiderQueen.MODE_DOWNLOAD)
        }
        currentTask = null
        currentSpider = null
        // Stop speed reminder
        speedReminder.stop()
        if (info == null) {
            return null
        }

        // Update state
        info.state = DownloadInfo.STATE_NONE
        // Update in DB
        persistAsync { EhDB.putDownloadInfo(info) }
        // Listener
        downloadListener?.onCancel(info)
        return info
    }

    // Update in DB
    // Update downloadListener
    private fun stopRangeDownloadInternal(gidList: LongList) {
        // Two-way
        if (gidList.size < waiting.size) {
            for (i in 0 until gidList.size) {
                stopDownloadInternal(gidList[i])
            }
        } else {
            // Check current task
            if (currentTask?.gid?.let(gidList::contains) == true) {
                // Stop current
                stopCurrentDownloadInternal()
            }

            // Check all in wait list
            val iterator = waiting.iterator()
            while (iterator.hasNext()) {
                val info = iterator.next()
                if (gidList.contains(info.gid)) {
                    // Remove from wait list
                    iterator.remove()
                    // Update state
                    info.state = DownloadInfo.STATE_NONE
                    // Update in DB
                    persistAsync { EhDB.putDownloadInfo(info) }
                }
            }
        }
    }

    /**
     * @param label Not allow new label
     */
    fun changeLabel(list: List<DownloadInfo>, label: String?) {
        if (label != null && !containLabel(label)) {
            Log.e(TAG, "Not exits label: $label")
            return
        }
        val dstList: MutableList<DownloadInfo>? = getInfoListForLabel(label)
        if (dstList == null) {
            Log.e(TAG, "Can't find label with label: $label")
            return
        }
        for (info in list) {
            if (info.label == label) {
                continue
            }
            val srcList: MutableList<DownloadInfo>? = getInfoListForLabel(info.label)
            if (srcList == null) {
                Log.e(TAG, "Can't find label with label: " + info.label)
                continue
            }
            srcList.remove(info)
            dstList.add(info)
            info.label = label
            dstList.sortByDateDescending()

            // Save to DB
            persistAsync { EhDB.putDownloadInfo(info) }
        }
        for (l in infoListeners) {
            l.onReload()
        }
    }

    fun addLabel(label: String?) {
        if (label == null || containLabel(label)) {
            return
        }
        val raw = DownloadLabel().apply {
            this.label = label
            time = System.currentTimeMillis()
        }
        labels.add(raw)
        persistAsync { EhDB.addDownloadLabel(raw) }
        infoListsByLabel[label] = LinkedList()
        for (l in infoListeners) {
            l.onUpdateLabels()
        }
    }

    fun moveLabelInMemory(fromPosition: Int, toPosition: Int) {
        if (fromPosition == toPosition || fromPosition !in labels.indices || toPosition !in labels.indices) return
        val item = labels.removeAt(fromPosition)
        labels.add(toPosition, item)
    }

    fun commitMoveLabel(fromPosition: Int, toPosition: Int) {
        if (fromPosition == toPosition) return
        persistAsync { EhDB.moveDownloadLabel(fromPosition, toPosition) }
        for (l in infoListeners) {
            l.onUpdateLabels()
        }
    }

    fun renameLabel(from: String, to: String) {
        // Find in label list
        var found = false
        for (raw in labels) {
            if (from == raw.label) {
                found = true
                raw.label = to
                // Update in DB
                persistAsync { EhDB.updateDownloadLabel(raw) }
                break
            }
        }
        if (!found) {
            return
        }
        val list = infoListsByLabel.remove(from) ?: return

        // Update info label
        for (info in list) {
            info.label = to
            // Update in DB
            persistAsync { EhDB.putDownloadInfo(info) }
        }
        // Put list back with new label
        infoListsByLabel[to] = list

        // Notify listener
        for (l in infoListeners) {
            l.onRenameLabel(from, to)
        }
    }

    fun deleteLabel(label: String) {
        // Find in label list and remove
        var found = false
        val iterator = labels.iterator()
        while (iterator.hasNext()) {
            val raw = iterator.next()
            if (label == raw.label) {
                found = true
                iterator.remove()
                persistAsync { EhDB.removeDownloadLabel(raw) }
                break
            }
        }
        if (!found) {
            return
        }
        val list = infoListsByLabel.remove(label) ?: return

        // Update info label
        for (info in list) {
            info.label = null
            // Update in DB
            persistAsync { EhDB.putDownloadInfo(info) }
            defaultInfo.add(info)
        }

        // Sort
        defaultInfo.sortByDateDescending()

        // Notify listener
        for (l in infoListeners) {
            l.onChange()
        }
    }

    val isIdle: Boolean
        get() = currentTask == null && waiting.isEmpty()

    override fun onGetPages(pages: Int) {
        var task = notifyTasks.pop()
        if (task == null) {
            task = NotifyTask()
        }
        task.prepareGetPages(pages)
        SimpleHandler.instance.post(task)
    }

    override fun onPrepareFailed() {
        var task = notifyTasks.pop()
        if (task == null) {
            task = NotifyTask()
        }
        task.prepareFinish(0, 0, -1, failed = true)
        SimpleHandler.instance.post(task)
    }

    override fun onGet509(index: Int) {
        var task = notifyTasks.pop()
        if (task == null) {
            task = NotifyTask()
        }
        task.prepareGet509(index)
        SimpleHandler.instance.post(task)
    }

    override fun onPageDownload(
        index: Int,
        contentLength: Long,
        receivedSize: Long,
        bytesRead: Int,
    ) {
        var task = notifyTasks.pop()
        if (task == null) {
            task = NotifyTask()
        }
        task.preparePageDownload(index, contentLength, receivedSize, bytesRead)
        SimpleHandler.instance.post(task)
    }

    override fun onPageSuccess(index: Int, finished: Int, downloaded: Int, total: Int) {
        var task = notifyTasks.pop()
        if (task == null) {
            task = NotifyTask()
        }
        task.preparePageSuccess(index, finished, downloaded, total)
        SimpleHandler.instance.post(task)
    }

    override fun onPageFailure(
        index: Int,
        error: String?,
        finished: Int,
        downloaded: Int,
        total: Int,
    ) {
        var task = notifyTasks.pop()
        if (task == null) {
            task = NotifyTask()
        }
        task.preparePageFailure(index, error, finished, downloaded, total)
        SimpleHandler.instance.post(task)
    }

    override fun onFinish(finished: Int, downloaded: Int, total: Int) {
        var task = notifyTasks.pop()
        if (task == null) {
            task = NotifyTask()
        }
        task.prepareFinish(finished, downloaded, total)
        SimpleHandler.instance.post(task)
    }

    override fun onGetImageSuccess(index: Int, image: Image?) {
        // Ignore
    }

    override fun onGetImageFailure(index: Int, error: String?) {
        // Ignore
    }

    interface DownloadInfoListener {
        /**
         * Add the special info to the special position
         */
        fun onAdd(info: DownloadInfo, list: List<DownloadInfo>, position: Int)

        /**
         * The special info is changed
         */
        fun onUpdate(info: DownloadInfo, list: List<DownloadInfo>)

        /**
         * Maybe all data is changed, but size is the same
         */
        fun onUpdateAll()

        /**
         * Maybe all data is changed, maybe list is changed
         */
        fun onReload()

        /**
         * The list is gone, use default list please
         */
        fun onChange()

        /**
         * Rename label
         */
        fun onRenameLabel(from: String, to: String)

        /**
         * Remove the special info from the special position
         */
        fun onRemove(info: DownloadInfo, list: List<DownloadInfo>, position: Int)
        fun onUpdateLabels()
    }

    interface DownloadListener {
        /**
         * Get 509 error
         */
        fun onGet509()

        /**
         * Start download
         */
        fun onStart(info: DownloadInfo)

        /**
         * Update download speed
         */
        fun onDownload(info: DownloadInfo)

        /**
         * Update page downloaded
         */
        fun onGetPage(info: DownloadInfo)

        /**
         * Download done
         */
        fun onFinish(info: DownloadInfo)

        /**
         * Download done
         */
        fun onCancel(info: DownloadInfo)
    }

    private class NotifyTask : Runnable {
        private var type = 0
        private var pages = 0
        private var index = 0
        private var contentLength: Long = 0
        private var receivedSize: Long = 0
        private var bytesRead = 0
        private var error: String? = null
        private var finished = 0
        private var downloaded = 0
        private var total = 0
        private var failed = false
        fun prepareGetPages(pages: Int) {
            type = TYPE_ON_GET_PAGES
            this.pages = pages
        }

        fun prepareGet509(index: Int) {
            type = TYPE_ON_GET_509
            this.index = index
        }

        fun preparePageDownload(
            index: Int,
            contentLength: Long,
            receivedSize: Long,
            bytesRead: Int,
        ) {
            type = TYPE_ON_PAGE_DOWNLOAD
            this.index = index
            this.contentLength = contentLength
            this.receivedSize = receivedSize
            this.bytesRead = bytesRead
        }

        fun preparePageSuccess(index: Int, finished: Int, downloaded: Int, total: Int) {
            type = TYPE_ON_PAGE_SUCCESS
            this.index = index
            this.finished = finished
            this.downloaded = downloaded
            this.total = total
        }

        fun preparePageFailure(
            index: Int,
            error: String?,
            finished: Int,
            downloaded: Int,
            total: Int,
        ) {
            type = TYPE_ON_PAGE_FAILURE
            this.index = index
            this.error = error
            this.finished = finished
            this.downloaded = downloaded
            this.total = total
        }

        fun prepareFinish(finished: Int, downloaded: Int, total: Int, failed: Boolean = false) {
            type = TYPE_ON_FINISH
            this.failed = failed
            this.finished = finished
            this.downloaded = downloaded
            this.total = total
        }

        override fun run() {
            when (type) {
                TYPE_ON_GET_PAGES -> {
                    val info = currentTask
                    if (info == null) {
                        Log.e(TAG, "Current task is null, but it should not be")
                    } else {
                        info.total = pages
                        val list: List<DownloadInfo>? = getInfoListForLabel(info.label)
                        if (list != null) {
                            for (l in infoListeners) {
                                l.onUpdate(info, list)
                            }
                        }
                    }
                }
                TYPE_ON_GET_509 -> {
                    downloadListener?.onGet509()
                }
                TYPE_ON_PAGE_DOWNLOAD -> speedReminder.onDownload(
                    index,
                    contentLength,
                    receivedSize,
                    bytesRead,
                )
                TYPE_ON_PAGE_SUCCESS -> {
                    speedReminder.onDone(index)
                    val info = currentTask
                    if (info == null) {
                        Log.e(TAG, "Current task is null, but it should not be")
                    } else {
                        info.finished = finished
                        info.downloaded = downloaded
                        info.total = total
                        downloadListener?.onGetPage(info)
                        val list: List<DownloadInfo>? = getInfoListForLabel(info.label)
                        if (list != null) {
                            for (l in infoListeners) {
                                l.onUpdate(info, list)
                            }
                        }
                    }
                }
                TYPE_ON_PAGE_FAILURE -> {
                    speedReminder.onDone(index)
                    val info = currentTask
                    if (info == null) {
                        Log.e(TAG, "Current task is null, but it should not be")
                    } else {
                        info.finished = finished
                        info.downloaded = downloaded
                        info.total = total
                        val list: List<DownloadInfo>? = getInfoListForLabel(info.label)
                        if (list != null) {
                            for (l in infoListeners) {
                                l.onUpdate(info, list)
                            }
                        }
                    }
                }
                TYPE_ON_FINISH -> {
                    speedReminder.onFinish()
                    // Download done
                    val info = currentTask
                    currentTask = null
                    val spider = currentSpider
                    currentSpider = null
                    // Release spider
                    if (spider != null) {
                        spider.removeOnSpiderListener(DownloadManager)
                        SpiderQueen.releaseSpiderQueen(spider, SpiderQueen.MODE_DOWNLOAD)
                    }
                    // Check null
                    if (info == null || spider == null) {
                        Log.e(TAG, "Current stuff is null, but it should not be")
                    } else {
                        // Stop speed count
                        speedReminder.stop()
                        // Update state
                        info.finished = finished
                        info.downloaded = downloaded
                        info.total = total
                        // The page list is unknown when the gallery failed to prepare
                        info.legacy = if (failed) -1 else total - finished
                        if (info.legacy == 0) {
                            info.state = DownloadInfo.STATE_FINISH
                        } else {
                            info.state = DownloadInfo.STATE_FAILED
                        }
                        // Update in DB
                        persistAsync { EhDB.putDownloadInfo(info) }
                        // Notify
                        downloadListener?.onFinish(info)
                        val list: List<DownloadInfo>? = getInfoListForLabel(info.label)
                        if (list != null) {
                            for (l in infoListeners) {
                                l.onUpdate(info, list)
                            }
                        }
                        // Start next download
                        ensureDownload()
                    }
                }
            }
            notifyTasks.push(this)
        }
    }

    internal class SpeedReminder : Runnable {
        private val contentLengthMap = SparseLongArray()
        private val receivedSizeMap = SparseLongArray()
        private var stopped = true
        private var bytesRead: Long = 0
        private var oldSpeed: Long = -1
        fun start() {
            if (stopped) {
                stopped = false
                SimpleHandler.instance.post(this)
            }
        }

        fun stop() {
            if (!stopped) {
                stopped = true
                bytesRead = 0
                oldSpeed = -1
                contentLengthMap.clear()
                receivedSizeMap.clear()
                SimpleHandler.instance.removeCallbacks(this)
            }
        }

        fun onDownload(index: Int, contentLength: Long, receivedSize: Long, bytesRead: Int) {
            contentLengthMap.put(index, contentLength)
            receivedSizeMap.put(index, receivedSize)
            this.bytesRead += bytesRead.toLong()
        }

        fun onDone(index: Int) {
            contentLengthMap.delete(index)
            receivedSizeMap.delete(index)
        }

        fun onFinish() {
            contentLengthMap.clear()
            receivedSizeMap.clear()
        }

        override fun run() {
            val info = currentTask
            if (info != null) {
                var newSpeed = bytesRead / 2
                if (oldSpeed != -1L) {
                    newSpeed =
                        MathUtils.lerp(oldSpeed.toFloat(), newSpeed.toFloat(), 0.75f).toLong()
                }
                oldSpeed = newSpeed
                info.speed = newSpeed

                // Calculate remaining
                if (info.total <= 0) {
                    info.remaining = -1
                } else if (newSpeed == 0L) {
                    info.remaining = 300L * 24L * 60L * 60L * 1000L // 300 days
                } else {
                    var downloadingCount = 0
                    var downloadingContentLengthSum: Long = 0
                    var totalSize: Long = 0
                    for (i in 0 until maxOf(contentLengthMap.size, receivedSizeMap.size)) {
                        val contentLength = contentLengthMap.valueAt(i)
                        val receivedSize = receivedSizeMap.valueAt(i)
                        downloadingCount++
                        downloadingContentLengthSum += contentLength
                        totalSize += contentLength - receivedSize
                    }
                    if (downloadingCount != 0) {
                        totalSize += downloadingContentLengthSum * (info.total - info.downloaded - downloadingCount) / downloadingCount
                        info.remaining = totalSize / newSpeed * 1000
                    }
                }
                downloadListener?.onDownload(info)
                val list: List<DownloadInfo>? = getInfoListForLabel(info.label)
                if (list != null) {
                    for (l in infoListeners) {
                        l.onUpdate(info, list)
                    }
                }
            }
            bytesRead = 0
            if (!stopped) {
                SimpleHandler.instance.postDelayed(this, 2000)
            }
        }
    }

    private val TAG = DownloadManager::class.java.simpleName
    private const val TYPE_ON_GET_PAGES = 0
    private const val TYPE_ON_GET_509 = 1
    private const val TYPE_ON_PAGE_DOWNLOAD = 2
    private const val TYPE_ON_PAGE_SUCCESS = 3
    private const val TYPE_ON_PAGE_FAILURE = 4
    private const val TYPE_ON_FINISH = 5

    private fun MutableList<DownloadInfo>.sortByDateDescending() {
        sortByDescending { it.time }
    }
}
