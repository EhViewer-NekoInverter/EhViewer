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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

object EhFilter {
    private val titleFilters = mutableListOf<Filter>()
    private val uploaderFilters = mutableListOf<Filter>()
    private val tagFilters = mutableListOf<Filter>()
    private val tagNamespaceFilters = mutableListOf<Filter>()
    private val commenterFilters = mutableListOf<Filter>()
    private val commentFilters = mutableListOf<Filter>()

    private const val MODE_TITLE = 0
    const val MODE_UPLOADER = 1
    const val MODE_TAG = 2
    private const val MODE_TAG_NAMESPACE = 3
    const val MODE_COMMENTER = 4
    private const val MODE_COMMENT = 5
    private val TAG = EhFilter::class.java.simpleName

    @OptIn(ExperimentalCoroutinesApi::class)
    private val dbScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    init {
        runBlocking(Dispatchers.IO) { EhDB.getAllFilter() }.forEach { filter ->
            when (filter.mode) {
                MODE_TITLE -> {
                    filter.text = filter.text?.lowercase()
                    filter.text?.let { titleFilters.add(filter) }
                }
                MODE_TAG -> {
                    filter.text = filter.text?.lowercase()
                    filter.text?.let { tagFilters.add(filter) }
                }
                MODE_TAG_NAMESPACE -> {
                    filter.text = filter.text?.lowercase()
                    filter.text?.let { tagNamespaceFilters.add(filter) }
                }
                MODE_UPLOADER -> uploaderFilters.add(filter)
                MODE_COMMENTER -> commenterFilters.add(filter)
                MODE_COMMENT -> commentFilters.add(filter)
                else -> Log.d(TAG, "Unknown mode: ${filter.mode}")
            }
        }
    }

    val titleFilterList: List<Filter>
        get() = titleFilters
    val uploaderFilterList: List<Filter>
        get() = uploaderFilters
    val tagFilterList: List<Filter>
        get() = tagFilters
    val tagNamespaceFilterList: List<Filter>
        get() = tagNamespaceFilters
    val commenterFilterList: List<Filter>
        get() = commenterFilters
    val commentFilterList: List<Filter>
        get() = commentFilters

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
            MODE_TITLE -> titleFilters
            MODE_TAG -> tagFilters
            MODE_TAG_NAMESPACE -> tagNamespaceFilters
            MODE_UPLOADER -> uploaderFilters
            MODE_COMMENTER -> commenterFilters
            MODE_COMMENT -> commentFilters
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
            MODE_TITLE -> titleFilters.remove(filter)
            MODE_TAG -> tagFilters.remove(filter)
            MODE_TAG_NAMESPACE -> tagNamespaceFilters.remove(filter)
            MODE_UPLOADER -> uploaderFilters.remove(filter)
            MODE_COMMENTER -> commenterFilters.remove(filter)
            MODE_COMMENT -> commentFilters.remove(filter)
            else -> Log.d(TAG, "Unknown mode: ${filter.mode}")
        }
    }

    @Synchronized
    fun needTags(): Boolean = tagFilters.isNotEmpty() || tagNamespaceFilters.isNotEmpty()

    @Synchronized
    fun filterTitle(info: GalleryInfo?): Boolean {
        val info = info ?: return false
        val title = info.title?.lowercase() ?: return true
        return titleFilters.none {
            it.enable == true && it.text?.let(title::contains) == true
        }
    }

    @Synchronized
    fun filterUploader(info: GalleryInfo?): Boolean {
        val info = info ?: return false
        val uploader = info.uploader ?: return true
        return uploaderFilters.none { it.enable == true && uploader == it.text }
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
        return if (tagNamespace != null &&
            filterNamespace != null &&
            tagNamespace != filterNamespace
        ) {
            false
        } else {
            tagName == filterName
        }
    }

    @Synchronized
    fun filterTag(info: GalleryInfo?): Boolean {
        val info = info ?: return false
        val tags = info.simpleTags ?: return true
        return tags.none { tag ->
            tagFilters.any { it.enable == true && matchTag(tag, it.text) }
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
            tagNamespaceFilters.any { it.enable == true && matchTagNamespace(tag, it.text) }
        }
    }

    @Synchronized
    fun filterCommenter(commenter: String?): Boolean {
        commenter ?: return false
        return commenterFilters.none { it.enable == true && commenter == it.text }
    }

    @Synchronized
    fun filterComment(comment: String?): Boolean {
        comment ?: return false
        return commentFilters.none { filter ->
            filter.enable == true && filter.text?.let { Regex(it).containsMatchIn(comment) } == true
        }
    }
}
