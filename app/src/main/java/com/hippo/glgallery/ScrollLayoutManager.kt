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

import android.content.Context
import android.util.Log
import com.hippo.glview.anim.Animation
import com.hippo.glview.view.GLView
import com.hippo.glview.widget.GLProgressView
import com.hippo.glview.widget.GLTextureView
import com.hippo.yorozuya.AnimationUtils
import com.hippo.yorozuya.AssertUtils
import com.hippo.yorozuya.MathUtils
import java.util.LinkedList

internal class ScrollLayoutManager(context: Context, galleryView: GalleryView, private var interval: Int) :
    GalleryView.LayoutManager(galleryView) {
    private val pages = LinkedList<GalleryPageView>()
    private val tempPages = LinkedList<GalleryPageView>()
    private val pageFling = PageFling(context)
    private val smoothScaler = SmoothScaler()
    private var adapter: GalleryView.Adapter? = null
    private var progress: GLProgressView? = null
    private var errorStr: String? = null
    private var errorView: GLTextureView? = null
    private var scale = DEFAULT_SCALE
    private var offsetX = 0
    private var offsetY = 0
    private var keepTopPageIndex = GalleryPageView.INVALID_INDEX
    private var keepTop = INVALID_TOP
    private var firstShownPageIndex = GalleryPageView.INVALID_INDEX
    private var scrollUp = false
    private var flingUp = false
    private var stopAnimationFinger = false
    private var index = 0
    private var bottomStateBottom = 0
    private var bottomStateHasNext = false

    fun setInterval(interval: Int) {
        if (this.interval == interval) return
        if (adapter != null) {
            val index = getInternalCurrentIndex()
            val adapter = onDetach()
            this.interval = interval
            onAttach(adapter)
            setCurrentIndex(index)
            mGalleryView.requestFill()
        } else {
            this.interval = interval
        }
    }

    private fun resetParameters() {
        scale = DEFAULT_SCALE
        offsetX = 0
        offsetY = 0
        keepTopPageIndex = GalleryPageView.INVALID_INDEX
        keepTop = INVALID_TOP
        firstShownPageIndex = GalleryPageView.INVALID_INDEX
        scrollUp = false
        flingUp = false
        stopAnimationFinger = false
    }

    private fun cancelAllAnimations(): Boolean {
        val running = pageFling.isRunning() || smoothScaler.isRunning()
        pageFling.cancel()
        smoothScaler.cancel()
        return running
    }

    override fun onAttach(iterator: GalleryView.Adapter) {
        AssertUtils.assertNull("The ScrollLayoutManager is attached", adapter)
        adapter = iterator
        resetParameters()
    }

    private fun removeProgress() {
        progress?.let { mGalleryView.removeComponent(it) }
        progress = null
    }

    private fun removeErrorView() {
        errorView?.let {
            mGalleryView.removeComponent(it)
            mGalleryView.releaseErrorView(it)
            errorView = null
            errorStr = null
        }
    }

    private fun removePage(page: GalleryPageView) {
        mGalleryView.removeComponent(page)
        adapter!!.unbind(page)
        mGalleryView.releasePage(page)
    }

    private fun removeAllPages() {
        for (page in pages) removePage(page)
        pages.clear()
    }

    override fun onDetach(): GalleryView.Adapter {
        AssertUtils.assertNotNull("The PagerLayoutManager is not attached", adapter)
        cancelAllAnimations()
        removeProgress()
        removeErrorView()
        removeAllPages()
        val result = adapter!!
        adapter = null
        return result
    }

    private fun obtainPage(): GalleryPageView = mGalleryView.obtainPage().also {
        it.getImageView().setScaleOffset(ImageView.SCALE_FIT, ImageView.START_POSITION_TOP_RIGHT, 1f)
    }

    private fun getPageForIndex(pages: MutableList<GalleryPageView>, index: Int, remove: Boolean): GalleryPageView? {
        val iterator = pages.iterator()
        while (iterator.hasNext()) {
            val page = iterator.next()
            if (index == page.getIndex()) {
                if (remove) iterator.remove()
                return page
            }
        }
        return null
    }

    private fun isInScreen(page: GalleryPageView, includeFirst: Boolean): Boolean {
        val height = mGalleryView.getHeight()
        val bounds = page.bounds()
        return (includeFirst && bounds.top >= 0 && bounds.top < height) ||
            (bounds.bottom > 0 && bounds.bottom <= height) || (bounds.top < 0 && bounds.bottom > height)
    }

    private fun getReservation(): Float = Math.max(RESERVATION, ((1 + 2 * RESERVATION) * scale - 1) / 2)

    private fun fillPages(initialIndex: Int, initialOffset: Int) {
        var startIndex = initialIndex
        var startOffset = initialOffset
        val adapter = adapter!!
        val gallery = mGalleryView
        val width = gallery.getWidth()
        val height = gallery.getHeight()
        val pageWidth = (width * scale).toInt()
        val size = adapter.size()
        val reservation = getReservation()
        val minY = (-height * reservation).toInt()
        val maxY = (height * (1 + reservation)).toInt()
        val widthSpec = GLView.MeasureSpec.makeMeasureSpec(pageWidth, GLView.MeasureSpec.EXACTLY)
        val heightSpec = GLView.MeasureSpec.makeMeasureSpec(height, GLView.MeasureSpec.UNSPECIFIED)
        if (startIndex < 0) {
            startIndex = 0
            startOffset = 0
        } else if (startIndex >= size) {
            startIndex = size - 1
            startOffset = 0
        } else if (startOffset < minY) {
            while (true) {
                val page = getPageForIndex(pages, startIndex, false)
                if (page == null) {
                    startOffset = minY
                    break
                }
                page.measure(widthSpec, heightSpec)
                if (startOffset + page.getHeight() > minY) break
                if (size - 1 == startIndex) {
                    startOffset = 0
                    break
                }
                ++startIndex
                startOffset += page.getHeight() + interval
                if (startOffset >= minY) break
            }
        } else if (startOffset >= maxY) {
            if (startIndex == 0) {
                startOffset = 0
            } else {
                --startIndex
                var startBottom = startOffset - interval
                while (true) {
                    val page = getPageForIndex(pages, startIndex, false)
                    if (page == null) {
                        startOffset = maxY - 1
                        break
                    }
                    page.measure(widthSpec, heightSpec)
                    startOffset = startBottom - page.getHeight()
                    if (startOffset < maxY) break
                    if (startIndex == 0) {
                        startOffset = 0
                        break
                    }
                    --startIndex
                    startBottom = startOffset - interval
                }
            }
        }

        tempPages.addAll(pages)
        pages.clear()
        val margin = pageWidth - width
        offsetX = if (margin >= 0) MathUtils.clamp(offsetX, -margin, 0) else -margin / 2
        fun getOrCreate(pageIndex: Int): GalleryPageView {
            val existing = getPageForIndex(tempPages, pageIndex, true)
            if (existing != null) return existing
            val page = obtainPage()
            gallery.addComponent(page)
            adapter.bind(page, pageIndex)
            return page
        }

        var page = getOrCreate(startIndex)
        pages.add(page)
        page.measure(widthSpec, heightSpec)
        page.layout(offsetX, startOffset, offsetX + pageWidth, startOffset + page.getMeasuredHeight())
        var bottomOffset = startOffset - interval
        var topOffset = startOffset + page.getMeasuredHeight() + interval
        var pageIndex = startIndex - 1
        while (bottomOffset > minY && pageIndex >= 0) {
            page = getOrCreate(pageIndex)
            pages.addFirst(page)
            page.measure(widthSpec, heightSpec)
            page.layout(offsetX, bottomOffset - page.getMeasuredHeight(), offsetX + pageWidth, bottomOffset)
            bottomOffset -= page.getMeasuredHeight() + interval
            pageIndex--
        }
        page = pages.first()
        if (page.getIndex() == 0 && page.bounds().top > 0) {
            val offset = -page.bounds().top
            for (p in pages) p.offsetTopAndBottom(offset)
            topOffset += offset
        }
        pageIndex = startIndex + 1
        while (topOffset < maxY && pageIndex < size) {
            page = getOrCreate(pageIndex)
            pages.addLast(page)
            page.measure(widthSpec, heightSpec)
            page.layout(offsetX, topOffset, offsetX + pageWidth, topOffset + page.getMeasuredHeight())
            topOffset += page.getMeasuredHeight() + interval
            pageIndex++
        }
        if (size - 1 == pages.last().getIndex()) {
            while (true) {
                val pagesBottom = pages.last().bounds().bottom
                if (pagesBottom >= height) break
                page = pages.first()
                pageIndex = page.getIndex()
                if (pageIndex == 0) break
                --pageIndex
                val pagesTop = page.bounds().top
                page = getOrCreate(pageIndex)
                pages.addFirst(page)
                page.measure(widthSpec, heightSpec)
                val offset = Math.min(height - pagesBottom, page.getMeasuredHeight())
                for (p in pages) p.offsetTopAndBottom(offset)
                val bottom = pagesTop - interval + offset
                page.layout(offsetX, bottom - page.getMeasuredHeight(), offsetX + pageWidth, bottom)
            }
        }
        for (p in tempPages) removePage(p)
        tempPages.clear()
        if (pages.isNotEmpty()) {
            page = pages.first()
            index = page.getIndex()
            offsetY = page.bounds().top
        }
    }

    override fun onFill() {
        AssertUtils.assertNotNull("The PagerLayoutManager is not attached", adapter)
        val adapter = adapter!!
        val size = adapter.size()
        if (size == 0) {
            val error = mGalleryView.getEmptyStr()
            removeProgress()
            removeAllPages()
            if (errorView == null) {
                errorView = mGalleryView.obtainErrorView()
                mGalleryView.addComponent(errorView)
            }
            if (error != errorStr) {
                errorStr = error
                mGalleryView.bindErrorView(errorView!!, error)
            }
            placeCenter(errorView!!)
        } else {
            removeProgress()
            removeErrorView()
            var current = index
            if (current < 0) {
                Log.e(TAG, "index < 0, index = $current")
                current = 0
                index = current
                removeAllPages()
            } else if (current >= size) {
                Log.e(TAG, "index >= size, index = $current, size = $size")
                current = size - 1
                index = current
                removeAllPages()
            }
            var top = INVALID_TOP
            val topIndex = if (keepTopPageIndex != GalleryPageView.INVALID_INDEX) {
                val value = keepTopPageIndex
                top = keepTop
                keepTopPageIndex = GalleryPageView.INVALID_INDEX
                value
            } else {
                firstShownPageIndex
            }
            if (topIndex != GalleryPageView.INVALID_INDEX && top == INVALID_TOP) {
                top = offsetY
                for (page in pages) {
                    if (topIndex == page.getIndex()) break
                    top += page.getHeight() + interval
                }
            }
            fillPages(if (topIndex != GalleryPageView.INVALID_INDEX) topIndex else index, if (topIndex != GalleryPageView.INVALID_INDEX) top else offsetY)
            firstShownPageIndex = GalleryPageView.INVALID_INDEX
            for (page in pages) {
                if ((scrollUp || flingUp) && !page.isLoaded()) continue
                if (isInScreen(page, true)) {
                    firstShownPageIndex = page.getIndex()
                    break
                }
            }
        }
    }

    override fun onDown() {
        scrollUp = false
        stopAnimationFinger = cancelAllAnimations()
    }

    override fun onUp() {
        scrollUp = false
    }

    override fun onDoubleTapConfirmed(x: Float, y: Float) {
        if (pages.isEmpty()) return
        val end = if (scale < DEFAULT_SCALE - SCALE_ERROR) {
            DEFAULT_SCALE
        } else if (scale < MAX_SCALE - SCALE_ERROR) {
            MAX_SCALE
        } else {
            DEFAULT_SCALE
        }
        smoothScaler.startSmoothScaler(x, y, scale, end, 300)
    }

    private fun getBottomState() {
        var bottom = offsetY
        var i = 0
        for (page in pages) {
            if (i != 0) bottom += interval
            bottom += page.getHeight()
            i++
        }
        bottomStateBottom = bottom
        bottomStateHasNext = index + pages.size < adapter!!.size()
    }

    private fun scrollInternal(dx: Float, dy: Float): Boolean {
        if (pages.isEmpty()) return false
        val width = mGalleryView.getWidth()
        val height = mGalleryView.getHeight()
        val pageWidth = (width * scale).toInt()
        val reservation = getReservation()
        var needsFill = false
        var result = false
        val margin = pageWidth - width
        val dxInt = dx.toInt()
        if (margin > 0 && dxInt != 0) {
            val old = offsetX
            offsetX = MathUtils.clamp(old - dxInt, -margin, 0)
            if (offsetX != old) needsFill = true
        }
        var remainY = dy.toInt()
        while (remainY != 0) {
            if (remainY < 0) {
                val limit = if (index > 0) (-height * reservation).toInt() + interval else 0
                if (offsetY - remainY <= limit) {
                    offsetY -= remainY
                    remainY = 0
                    needsFill = true
                } else if (index > 0) {
                    offsetY = limit
                    ++offsetY
                    ++remainY
                    mGalleryView.forceFill()
                    needsFill = false
                } else {
                    if (offsetY != limit) {
                        offsetY = limit
                        needsFill = true
                    }
                    remainY = 0
                    result = true
                }
            } else {
                getBottomState()
                val bottom = bottomStateBottom
                val hasNext = bottomStateHasNext
                var limit = if (hasNext) (height * (1 + reservation)).toInt() - interval else height
                limit = Math.min(bottom, limit)
                if (bottom - remainY >= limit) {
                    offsetY -= remainY
                    remainY = 0
                    needsFill = true
                } else if (hasNext) {
                    offsetY -= bottom - limit
                    remainY += limit - bottom
                    --offsetY
                    --remainY
                    mGalleryView.forceFill()
                    needsFill = false
                } else {
                    if (offsetY != limit) {
                        offsetY -= bottom - limit
                        needsFill = true
                    }
                    remainY = 0
                    result = true
                }
            }
        }
        if (needsFill) mGalleryView.requestFill()
        return result
    }

    override fun onScroll(dx: Float, dy: Float, totalX: Float, totalY: Float, x: Float, y: Float) {
        keepTopPageIndex = GalleryPageView.INVALID_INDEX
        keepTop = INVALID_TOP
        scrollUp = dy < 0
        scrollInternal(dx, dy)
    }

    override fun onFling(velocityX: Float, velocityY: Float) {
        if (pages.isEmpty()) return
        keepTopPageIndex = GalleryPageView.INVALID_INDEX
        keepTop = INVALID_TOP
        flingUp = velocityY > 0
        val margin = (mGalleryView.getWidth() * scale).toInt() - mGalleryView.getWidth()
        val maxX = if (margin > 0) -offsetX else 0
        val minX = if (margin > 0) -margin + offsetX else 0
        val maxY = if (index > 0) Int.MAX_VALUE else -offsetY
        getBottomState()
        val minY = if (bottomStateHasNext) Int.MIN_VALUE else mGalleryView.getHeight() - bottomStateBottom
        pageFling.startFling(velocityX.toInt(), minX, maxX, velocityY.toInt(), minY, maxY)
    }

    override fun canScale(): Boolean = pages.isNotEmpty()

    override fun onScale(focusX: Float, focusY: Float, scale: Float) {
        if (pages.isEmpty()) return
        val oldScale = this.scale
        this.scale = MathUtils.clamp(oldScale * scale, MIN_SCALE, MAX_SCALE)
        val factor = this.scale / oldScale
        if (oldScale != this.scale) {
            var page: GalleryPageView? = null
            for (p in pages) {
                if (p.bounds().top < focusY) page = p else break
            }
            if (page != null) {
                keepTopPageIndex = page.getIndex()
                keepTop = page.bounds().top
                mGalleryView.forceFill()
                val oldTop = keepTop
                keepTop = INVALID_TOP
                val newOffsetX = (focusX - (focusX - offsetX) * factor).toInt()
                val newTop = if (page.isLoaded()) (focusY - (focusY - oldTop) * factor).toInt() else oldTop
                scrollInternal((offsetX - newOffsetX).toFloat(), (oldTop - newTop).toFloat())
            } else {
                Log.e(TAG, "Can't find target page")
                keepTopPageIndex = GalleryPageView.INVALID_INDEX
                keepTop = INVALID_TOP
                mGalleryView.forceFill()
            }
        }
    }

    override fun onUpdateAnimation(time: Long): Boolean {
        var invalidate = pageFling.calculate(time)
        invalidate = smoothScaler.calculate(time) or invalidate
        return invalidate
    }

    override fun onDataChanged() {
        AssertUtils.assertNotNull("The PagerLayoutManager is not attached", adapter)
        cancelAllAnimations()
        removeProgress()
        removeErrorView()
        removeAllPages()
        resetParameters()
        mGalleryView.requestFill()
    }

    override fun onPageLeft() {
        if (adapter!!.size() <= 0 || pages.isEmpty()) return
        if (index > 0 || offsetY < 0) {
            cancelAllAnimations()
            var previous: GalleryPageView? = null
            var first: GalleryPageView? = null
            for (page in pages) {
                if (isInScreen(page, true)) {
                    first = page
                    break
                }
                previous = page
            }
            val height = mGalleryView.getHeight()
            val maxOffset = height - interval
            if (first == null) {
                Log.e(TAG, "Can't find first shown page when paging left")
                offsetY += height / 2
            } else {
                val top = first.bounds().top
                if (top >= 0) {
                    if (previous == null) {
                        Log.e(TAG, "Can't find previous page when paging left and offsetY == 0")
                        offsetY += height / 2
                    } else {
                        offsetY += Math.min(maxOffset, -previous.bounds().top)
                    }
                } else {
                    offsetY += Math.min(maxOffset, -top)
                }
            }
            mGalleryView.requestFill()
        }
    }

    override fun onPageRight() {
        if (adapter!!.size() <= 0 || pages.isEmpty()) return
        getBottomState()
        if (bottomStateHasNext || bottomStateBottom > mGalleryView.getHeight()) {
            cancelAllAnimations()
            var last: GalleryPageView? = null
            var next: GalleryPageView? = null
            for (page in pages) {
                if (isInScreen(page, true)) {
                    last = page
                } else if (last != null) {
                    next = page
                    break
                }
            }
            val height = mGalleryView.getHeight()
            val maxOffset = height - interval
            if (last == null) {
                Log.e(TAG, "Can't find last shown page when paging left")
                offsetY -= height / 2
            } else {
                val bottom = last.bounds().bottom
                if (bottom <= height) {
                    if (next == null) {
                        Log.e(TAG, "Can't find previous page when paging left and offsetY == 0")
                        offsetY -= height / 2
                    } else {
                        offsetY -= Math.min(maxOffset, next.bounds().bottom - height)
                    }
                } else {
                    offsetY -= Math.min(maxOffset, bottom - height)
                }
            }
            mGalleryView.requestFill()
        }
    }

    override fun isTapOrPressDisable(): Boolean = stopAnimationFinger

    override fun findPageByIndex(index: Int): GalleryPageView? = pages.firstOrNull { it.getIndex() == index }

    override fun getCurrentIndex(): Int {
        var index = GalleryPageView.INVALID_INDEX
        for (page in pages) if (isInScreen(page, false)) index = page.getIndex()
        return index
    }

    override fun setCurrentIndex(index: Int) {
        var size = adapter!!.size()
        if (size <= 0) size = Int.MAX_VALUE
        if (index < 0 || index >= size) return
        keepTopPageIndex = index
        keepTop = INVALID_TOP
        if (pages.isEmpty()) {
            this.index = index
        } else {
            val target = pages.firstOrNull { it.getIndex() == index }
            if (target != null) {
                cancelAllAnimations()
                offsetY -= target.bounds().top
                mGalleryView.requestFill()
            } else {
                this.index = index
                offsetY = 0
                cancelAllAnimations()
                removeProgress()
                removeErrorView()
                removeAllPages()
                mGalleryView.requestFill()
            }
        }
    }

    override fun getIndexUnder(x: Float, y: Float): Int {
        for (page in pages) if (page.bounds().contains(x.toInt(), y.toInt())) return page.getIndex()
        return GalleryPageView.INVALID_INDEX
    }

    override fun getInternalCurrentIndex(): Int {
        val current = getCurrentIndex()
        return if (current == GalleryPageView.INVALID_INDEX) index else current
    }

    private inner class PageFling(context: Context) : Fling(context) {
        private var dx = 0
        private var dy = 0
        private var lastX = 0
        private var lastY = 0

        fun startFling(velocityX: Int, minX: Int, maxX: Int, velocityY: Int, minY: Int, maxY: Int) {
            dx = (getSplineFlingDistance(velocityX) * Math.signum(velocityX.toFloat())).toInt()
            dy = (getSplineFlingDistance(velocityY) * Math.signum(velocityY.toFloat())).toInt()
            lastX = 0
            lastY = 0
            var durationX = getSplineFlingDuration(velocityX)
            var durationY = getSplineFlingDuration(velocityY)
            if (dx < minX) {
                durationX = adjustDuration(dx, minX, durationX)
                dx = minX
            }
            if (dx > maxX) {
                durationX = adjustDuration(dx, maxX, durationX)
                dx = maxX
            }
            if (dy < minY) {
                durationY = adjustDuration(dy, minY, durationY)
                dy = minY
            }
            if (dy > maxY) {
                durationY = adjustDuration(dy, maxY, durationY)
                dy = maxY
            }
            if (dx == 0 && dy == 0) return
            setDuration(Math.max(durationX, durationY).toLong())
            start()
            mGalleryView.invalidate()
        }

        override fun onCalculate(progress: Float) {
            val x = (dx * progress).toInt()
            val y = (dy * progress).toInt()
            val offsetX = x - lastX
            val offsetY = y - lastY
            if (scrollInternal((-offsetX).toFloat(), (-offsetY).toFloat())) {
                cancel()
                onFinish()
            }
            lastX = x
            lastY = y
        }

        override fun onFinish() {
            flingUp = false
            getBottomState()
        }
    }

    private inner class SmoothScaler : Animation() {
        private var focusX = 0f
        private var focusY = 0f
        private var startScale = 0f
        private var endScale = 0f
        private var lastScale = 0f

        init {
            setInterpolator(AnimationUtils.FAST_SLOW_INTERPOLATOR)
        }

        fun startSmoothScaler(focusX: Float, focusY: Float, startScale: Float, endScale: Float, duration: Int) {
            this.focusX = focusX
            this.focusY = focusY
            this.startScale = startScale
            this.endScale = endScale
            lastScale = startScale
            setDuration(duration.toLong())
            start()
            mGalleryView.invalidate()
        }

        override fun onCalculate(progress: Float) {
            if (pages.isEmpty()) return
            val scale = MathUtils.lerp(startScale, endScale, progress)
            onScale(focusX, focusY, scale / lastScale)
            lastScale = scale
        }
    }

    companion object {
        private const val TAG = "ScrollLayoutManager"
        private const val RESERVATION = 0.5f
        private const val DEFAULT_SCALE = 1f
        private const val MAX_SCALE = 2f
        private const val MIN_SCALE = 0.3f
        private const val SCALE_ERROR = 0.01f
        private const val INVALID_TOP = Int.MAX_VALUE
    }
}
