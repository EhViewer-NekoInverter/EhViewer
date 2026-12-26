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
package com.hippo.glgallery

import androidx.annotation.CallSuper
import androidx.collection.lruCache
import com.hippo.ehviewer.Settings
import com.hippo.glview.image.ImageWrapper
import com.hippo.glview.view.GLRootView
import com.hippo.image.Image
import com.hippo.util.isAtLeastO
import com.hippo.yorozuya.OSUtils
import java.util.concurrent.ConcurrentHashMap

abstract class GalleryProvider {
    private val pendingPercents = ConcurrentHashMap<Int, PendingPercent>()
    private val imageCache = lruCache<Int, ImageWrapper>(
        maxSize = if (isAtLeastO) {
            (OSUtils.totalMemory / 12).toInt().coerceIn(MIN_CACHE_SIZE, MAX_CACHE_SIZE)
        } else {
            (OSUtils.appMaxMemory / 3 * 2).toInt()
        },
        sizeOf = { _, v -> v.width * v.height * if (v.animated) 20 else 4 },
        onEntryRemoved = { _, _, o, _ -> o.release() },
    )
    private val preloads = Settings.preloadImage.coerceIn(0, 100)
    private var lastRequestIndex = -1

    /** Receives page events on the GL thread, so that it can touch GL resources directly. */
    @Volatile
    var listener: Listener? = null

    @Volatile
    var glRoot: GLRootView? = null

    abstract suspend fun awaitReady(): Boolean

    abstract val isReady: Boolean

    abstract val size: Int

    abstract fun start()

    @CallSuper
    open fun stop() {
        imageCache.evictAll()
    }

    fun request(index: Int) {
        imageCache[index]?.let {
            notifyPageSucceed(index, it)
        } ?: onRequest(index)

        val preloadRange = if (index >= lastRequestIndex) {
            index + 1..(index + preloads).coerceAtMost(size - 1)
        } else {
            index - 1 downTo (index - preloads).coerceAtLeast(0)
        }
        val start = if (preloadRange.step > 0) preloadRange.first else preloadRange.last
        val end = if (preloadRange.step > 0) preloadRange.last else preloadRange.first
        preloadPages(
            preloadRange.filter { imageCache[it] == null },
            start - 8 to end + 8,
        )

        lastRequestIndex = index
    }

    fun forceRequest(index: Int) = onForceRequest(index)

    fun cancelRequest(index: Int) = onCancelRequest(index)

    fun removeCache(index: Int) {
        imageCache.remove(index)
    }

    protected abstract fun preloadPages(pages: List<Int>, pair: Pair<Int, Int>)

    protected abstract fun onRequest(index: Int)

    protected abstract fun onForceRequest(index: Int)

    protected abstract fun onCancelRequest(index: Int)

    fun notifyDataChanged(index: Int) = post(index) {
        if (index < 0) it.onDataChanged() else it.onDataChanged(index)
    }

    fun notifyPageWait(index: Int) = post(index) { it.onPageWait(index) }

    /** Progress updates are coalesced: only the latest percent of a page is delivered. */
    fun notifyPagePercent(index: Int, percent: Float) {
        val pending = PendingPercent(percent)
        pendingPercents.putIfAbsent(index, pending)?.let {
            it.percent = percent
            return
        }
        val posted = postNow {
            // A state change in between removes the entry, which makes this stale update a no-op
            if (pendingPercents.remove(index, pending)) it.onPagePercent(index, pending.percent)
        }
        if (!posted) pendingPercents.remove(index, pending)
    }

    fun notifyPageSucceed(index: Int, image: Image) {
        val imageWrapper = ImageWrapper(image)
        if (imageWrapper.obtain()) imageCache.put(index, imageWrapper)
        notifyPageSucceed(index, imageWrapper)
    }

    private fun notifyPageSucceed(index: Int, image: ImageWrapper) = post(index) { it.onPageSucceed(index, image) }

    fun notifyPageFailed(index: Int, error: String?) = post(index) { it.onPageFailed(index, error) }

    /** Posts a state change of [index], which supersedes any pending progress of that page. */
    private fun post(index: Int, action: (Listener) -> Unit) {
        pendingPercents.remove(index)
        postNow(action)
    }

    /** Returns false if there is nobody to deliver to. */
    private fun postNow(action: (Listener) -> Unit): Boolean {
        val listener = listener ?: return false
        val glRoot = glRoot ?: return false
        glRoot.addOnGLIdleListener { _, _ ->
            action(listener)
            false
        }
        return true
    }

    private class PendingPercent(@Volatile var percent: Float)

    interface Listener {
        fun onDataChanged()
        fun onPageWait(index: Int)
        fun onPagePercent(index: Int, percent: Float)
        fun onPageSucceed(index: Int, image: ImageWrapper?)
        fun onPageFailed(index: Int, error: String?)
        fun onDataChanged(index: Int)
    }

    companion object {
        private const val MAX_CACHE_SIZE = 512 * 1024 * 1024
        private const val MIN_CACHE_SIZE = 256 * 1024 * 1024
    }
}
