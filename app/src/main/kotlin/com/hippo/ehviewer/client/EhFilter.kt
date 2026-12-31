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
package com.hippo.ehviewer.client

import android.util.Log
import com.hippo.ehviewer.EhDB
import com.hippo.ehviewer.client.data.GalleryInfo
import com.hippo.ehviewer.dao.Filter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

object EhFilter {
    val titleFilterList: List<Filter>
        field = mutableListOf<Filter>()
    val uploaderFilterList: List<Filter>
        field = mutableListOf<Filter>()
    val tagFilterList: List<Filter>
        field = mutableListOf<Filter>()
    val tagNamespaceFilterList: List<Filter>
        field = mutableListOf<Filter>()
    val commenterFilterList: List<Filter>
        field = mutableListOf<Filter>()
    val commentFilterList: List<Filter>
        field = mutableListOf<Filter>()

    private const val MODE_TITLE = 0
    const val MODE_UPLOADER = 1
    const val MODE_TAG = 2
    private const val MODE_TAG_NAMESPACE = 3
    const val MODE_COMMENTER = 4
    private const val MODE_COMMENT = 5
    private val TAG = EhFilter::class.java.simpleName

    private val dbScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    init {
        runBlocking(Dispatchers.IO) { EhDB.getAllFilter() }.forEach { filter ->
            when (filter.mode) {
                MODE_TITLE -> {
                    filter.text = filter.text?.lowercase()
                    filter.text?.let { titleFilterList.add(filter) }
                }
                MODE_TAG -> {
                    filter.text = filter.text?.lowercase()
                    filter.text?.let { tagFilterList.add(filter) }
                }
                MODE_TAG_NAMESPACE -> {
                    filter.text = filter.text?.lowercase()
                    filter.text?.let { tagNamespaceFilterList.add(filter) }
                }
                MODE_UPLOADER -> uploaderFilterList.add(filter)
                MODE_COMMENTER -> commenterFilterList.add(filter)
                MODE_COMMENT -> commentFilterList.add(filter)
                else -> Log.d(TAG, "Unknown mode: ${filter.mode}")
            }
        }
    }

    fun applyTranslation(filter: Filter): String? {
        var text = filter.text ?: return null
        if (EhTagDatabase.isInitialized()) {
            when (filter.mode) {
                MODE_TAG_NAMESPACE -> {
                    EhTagDatabase.getTranslation(tag = text)?.let {
                        text = "$text ($it)"
                    }
                }
                MODE_TAG -> {
                    val index = text.indexOf(':')
                    if (index > 0) {
                        EhTagDatabase.getTranslation(
                            EhTagDatabase.namespaceToPrefix(text.substring(0, index)),
                            text.substring(index + 1),
                        )?.let {
                            text = "$text ($it)"
                        }
                    }
                }
            }
        }
        return text
    }

    @Synchronized
    fun addFilter(filter: Filter): Boolean {
        // enable filter by default before it is added to database
        filter.enable = true
        when (filter.mode) {
            MODE_TITLE, MODE_TAG, MODE_TAG_NAMESPACE -> {
                filter.text = filter.text?.lowercase() ?: return false
            }
        }
        val text = filter.text ?: return false
        val targetList = when (filter.mode) {
            MODE_TITLE -> titleFilterList
            MODE_TAG -> tagFilterList
            MODE_TAG_NAMESPACE -> tagNamespaceFilterList
            MODE_UPLOADER -> uploaderFilterList
            MODE_COMMENTER -> commenterFilterList
            MODE_COMMENT -> commentFilterList
            else -> {
                Log.d(TAG, "Unknown mode: ${filter.mode}")
                return false
            }
        }
        if (targetList.any { it.text == text }) return false
        targetList.add(filter)
        dbScope.launch { EhDB.addFilter(filter) }
        return true
    }

    @Synchronized
    fun triggerFilter(filter: Filter) {
        dbScope.launch { EhDB.triggerFilter(filter) }
    }

    @Synchronized
    fun deleteFilter(filter: Filter) {
        dbScope.launch { EhDB.deleteFilter(filter) }
        when (filter.mode) {
            MODE_TITLE -> titleFilterList.remove(filter)
            MODE_TAG -> tagFilterList.remove(filter)
            MODE_TAG_NAMESPACE -> tagNamespaceFilterList.remove(filter)
            MODE_UPLOADER -> uploaderFilterList.remove(filter)
            MODE_COMMENTER -> commenterFilterList.remove(filter)
            MODE_COMMENT -> commentFilterList.remove(filter)
            else -> Log.d(TAG, "Unknown mode: ${filter.mode}")
        }
    }

    @Synchronized
    fun needTags(): Boolean = tagFilterList.isNotEmpty() || tagNamespaceFilterList.isNotEmpty()

    @Synchronized
    fun filterTitle(info: GalleryInfo?): Boolean {
        val info = info ?: return false
        val title = info.title?.lowercase() ?: return true
        return titleFilterList.none {
            it.enable == true && it.text?.let(title::contains) == true
        }
    }

    @Synchronized
    fun filterUploader(info: GalleryInfo?): Boolean {
        val info = info ?: return false
        val uploader = info.uploader ?: return true
        return uploaderFilterList.none { it.enable == true && uploader == it.text }
    }

    private fun matchTag(tag: String, filter: String?): Boolean {
        filter ?: return false
        val tagNamespace: String?
        val tagName: String
        val filterNamespace: String?
        val filterName: String
        var index = tag.indexOf(':')
        if (index < 0) {
            tagNamespace = null
            tagName = tag
        } else {
            tagNamespace = tag.substring(0, index)
            tagName = tag.substring(index + 1)
        }
        index = filter.indexOf(':')
        if (index < 0) {
            filterNamespace = null
            filterName = filter
        } else {
            filterNamespace = filter.substring(0, index)
            filterName = filter.substring(index + 1)
        }
        return (tagNamespace == null || filterNamespace == null || tagNamespace == filterNamespace) && tagName == filterName
    }

    @Synchronized
    fun filterTag(info: GalleryInfo?): Boolean {
        val info = info ?: return false
        val tags = info.simpleTags ?: return true
        return tags.none { tag ->
            tagFilterList.any { it.enable == true && matchTag(tag, it.text) }
        }
    }

    private fun matchTagNamespace(tag: String, filter: String?): Boolean {
        filter ?: return false
        val index = tag.indexOf(':')
        return index >= 0 && tag.substring(0, index) == filter
    }

    @Synchronized
    fun filterTagNamespace(info: GalleryInfo?): Boolean {
        val info = info ?: return false
        val tags = info.simpleTags ?: return true
        return tags.none { tag ->
            tagNamespaceFilterList.any { it.enable == true && matchTagNamespace(tag, it.text) }
        }
    }

    @Synchronized
    fun filterCommenter(commenter: String?): Boolean {
        commenter ?: return false
        return commenterFilterList.none { it.enable == true && commenter == it.text }
    }

    @Synchronized
    fun filterComment(comment: String?): Boolean {
        comment ?: return false
        return commentFilterList.none { filter ->
            filter.enable == true && filter.text?.let { Regex(it).containsMatchIn(comment) } == true
        }
    }
}
