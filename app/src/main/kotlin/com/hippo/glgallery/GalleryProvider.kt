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
import androidx.annotation.IntDef
import androidx.collection.lruCache
import com.hippo.ehviewer.Settings
import com.hippo.glview.glrenderer.GLCanvas
import com.hippo.glview.image.ImageWrapper
import com.hippo.glview.view.GLRootView
import com.hippo.glview.view.GLRootView.OnGLIdleListener
import com.hippo.image.Image
import com.hippo.util.isAtLeastO
import com.hippo.yorozuya.ConcurrentPool
import com.hippo.yorozuya.MathUtils
import com.hippo.yorozuya.OSUtils

abstract class GalleryProvider {
    private val notifyTaskPool = ConcurrentPool<NotifyTask>(5)
    private val pendingProgress = mutableMapOf<Int, NotifyTask>()
    private val imageCache = lruCache<Int, ImageWrapper>(
        maxSize = if (isAtLeastO) {
            (OSUtils.totalMemory / 12).toInt().coerceIn(MIN_CACHE_SIZE, MAX_CACHE_SIZE)
        } else {
            (OSUtils.appMaxMemory / 3 * 2).toInt()
        },
        sizeOf = { _, v -> v.width * v.height * if (v.animated) 20 else 4 },
        onEntryRemoved = { _, _, o, _ -> o.release() },
    )
    private val preloads = MathUtils.clamp(Settings.preloadImage, 0, 100)

    @Volatile
    private var listener: Listener? = null

    @Volatile
    private var glRoot: GLRootView? = null

    abstract suspend fun awaitReady(): Boolean

    abstract val isReady: Boolean

    abstract fun start()

    @CallSuper
    open fun stop() {
        imageCache.evictAll()
    }

    fun setGLRoot(glRoot: GLRootView) {
        this.glRoot = glRoot
    }

    abstract val size: Int

    private var lastRequestIndex = -1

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

    fun forceRequest(index: Int) {
        onForceRequest(index)
    }

    fun removeCache(index: Int) {
        imageCache.remove(index)
    }

    protected abstract fun preloadPages(pages: List<Int>, pair: Pair<Int, Int>)

    protected abstract fun onRequest(index: Int)

    protected abstract fun onForceRequest(index: Int)

    fun cancelRequest(index: Int) {
        onCancelRequest(index)
    }

    protected abstract fun onCancelRequest(index: Int)

    fun setListener(listener: Listener?) {
        this.listener = listener
    }

    fun notifyDataChanged(index: Int) {
        notify(NotifyTask.TYPE_DATA_CHANGED, index, 0.0f, null, null)
    }

    fun notifyPageWait(index: Int) {
        notify(NotifyTask.TYPE_WAIT, index, 0.0f, null, null)
    }

    fun notifyPagePercent(index: Int, percent: Float) {
        notify(NotifyTask.TYPE_PERCENT, index, percent, null, null)
    }

    fun notifyPageSucceed(index: Int, image: Image) {
        val imageWrapper = ImageWrapper(image)
        if (imageWrapper.obtain()) imageCache.put(index, imageWrapper)
        notifyPageSucceed(index, imageWrapper)
    }

    private fun notifyPageSucceed(index: Int, image: ImageWrapper) {
        notify(NotifyTask.TYPE_SUCCEED, index, 0.0f, image, null)
    }

    fun notifyPageFailed(index: Int, error: String?) {
        notify(NotifyTask.TYPE_FAILED, index, 0.0f, null, error)
    }

    private fun notify(
        @NotifyTask.Type type: Int,
        index: Int,
        percent: Float,
        image: ImageWrapper?,
        error: String?,
    ) {
        val listener = listener ?: return
        val glRoot = glRoot ?: return
        synchronized(pendingProgress) {
            if (type == NotifyTask.TYPE_PERCENT) {
                pendingProgress[index]?.let {
                    it.updatePercent(percent)
                    return
                }
            } else {
                // Later progress must not be merged across a state change.
                pendingProgress.remove(index)
            }
            val task = notifyTaskPool.pop() ?: NotifyTask(listener, notifyTaskPool, pendingProgress)
            task.setData(type, index, percent, image, error)
            if (type == NotifyTask.TYPE_PERCENT) {
                pendingProgress[index] = task
            }
            glRoot.addOnGLIdleListener(task)
        }
    }

    interface Listener {
        fun onDataChanged()
        fun onPageWait(index: Int)
        fun onPagePercent(index: Int, percent: Float)
        fun onPageSucceed(index: Int, image: ImageWrapper?)
        fun onPageFailed(index: Int, error: String?)
        fun onDataChanged(index: Int)
    }

    private class NotifyTask(
        private val listener: Listener,
        private val pool: ConcurrentPool<NotifyTask>,
        private val pendingProgress: MutableMap<Int, NotifyTask>,
    ) : OnGLIdleListener {
        @Type
        private var type = 0
        private var indexValue = 0
        private var percent = 0f
        private var image: ImageWrapper? = null
        private var error: String? = null
        fun setData(
            @Type type: Int,
            index: Int,
            percent: Float,
            image: ImageWrapper?,
            error: String?,
        ) {
            this.type = type
            indexValue = index
            this.percent = percent
            this.image = image
            this.error = error
        }

        fun updatePercent(percent: Float) {
            this.percent = percent
        }

        override fun onGLIdle(canvas: GLCanvas, renderRequested: Boolean): Boolean {
            when (type) {
                TYPE_DATA_CHANGED -> if (indexValue < 0) {
                    listener.onDataChanged()
                } else {
                    listener.onDataChanged(indexValue)
                }
                TYPE_WAIT -> listener.onPageWait(indexValue)
                TYPE_PERCENT -> {
                    val percent = synchronized(pendingProgress) {
                        if (pendingProgress[indexValue] === this) pendingProgress.remove(indexValue)
                        percent
                    }
                    listener.onPagePercent(indexValue, percent)
                }
                TYPE_SUCCEED -> listener.onPageSucceed(indexValue, image)
                TYPE_FAILED -> listener.onPageFailed(indexValue, error)
            }

            // Clean data
            image = null
            error = null
            // Push back
            pool.push(this)
            return false
        }

        @IntDef(TYPE_DATA_CHANGED, TYPE_WAIT, TYPE_PERCENT, TYPE_SUCCEED, TYPE_FAILED)
        @Retention(
            AnnotationRetention.SOURCE,
        )
        annotation class Type
        companion object {
            const val TYPE_DATA_CHANGED = 0
            const val TYPE_WAIT = 1
            const val TYPE_PERCENT = 2
            const val TYPE_SUCCEED = 3
            const val TYPE_FAILED = 4
        }
    }

    companion object {
        private const val MAX_CACHE_SIZE = 512 * 1024 * 1024
        private const val MIN_CACHE_SIZE = 256 * 1024 * 1024
    }
}
