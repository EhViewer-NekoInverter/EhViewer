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
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import android.view.animation.Interpolator
import com.hippo.glview.anim.Animation
import com.hippo.glview.view.GLView
import com.hippo.glview.widget.GLProgressView
import com.hippo.glview.widget.GLTextureView
import com.hippo.yorozuya.AnimationUtils
import com.hippo.yorozuya.AssertUtils
import com.hippo.yorozuya.MathUtils
import java.util.Arrays
import java.util.BitSet

internal class PagerLayoutManager(
    context: Context,
    galleryView: GalleryView,
    private var scaleMode: Int,
    private var startPosition: Int,
    scaleValue: Float,
    private var interval: Int,
) : GalleryView.LayoutManager(galleryView), GalleryPageView.OnLoadedListener {
    private val smoothScroller = SmoothScroller()
    private val pageFling = PageFling(context)
    private val smoothScaler = SmoothScaler()
    private val detectedSpreads = BitSet()
    private val tempRect = Rect()
    private val pairMatrix = Matrix()
    private val baseRectPrimary = RectF()
    private val baseRectSecondary = RectF()
    private val dstRectPrimary = RectF()
    private val dstRectSecondary = RectF()
    private val tempRectF1 = RectF()
    private val tempRectF2 = RectF()
    private val tempRectF = RectF()
    private val matrixValues = FloatArray(9)
    private val pairLayoutValues = FloatArray(9)
    private val scaleState = ScaleState(scaleValue)
    private var adapter: GalleryView.Adapter? = null
    private var progress: GLProgressView? = null
    private var errorStr: String? = null
    private var errorView: GLTextureView? = null
    private var previous: GalleryPageView? = null
    private var current: GalleryPageView? = null
    private var next: GalleryPageView? = null
    private var previousSecondary: GalleryPageView? = null
    private var currentSecondary: GalleryPageView? = null
    private var nextSecondary: GalleryPageView? = null
    private var pendingPairRebind = false
    private var pendingCurrentPairReset = false
    private var pairUserScaled = false
    private var doublePageMode = false
    private var doublePageOffset = false
    private var mode = MODE_RIGHT_TO_LEFT
    private var pairBaseScale = 1f
    private var offset = 0
    private var canScrollBetweenPages = false
    private var stopAnimationFinger = false
    private var index = 0
    private var requestedIndex = GalleryPageView.INVALID_INDEX

    fun setDoublePageMode(enabled: Boolean) {
        if (doublePageMode == enabled) return
        adapter?.let { if (it.size() > 0) index = getRequestedIndex(it.size()) }
        doublePageMode = enabled
        if (adapter != null) resetAttachedPages()
    }

    fun setDoublePageOffset(enabled: Boolean) {
        if (doublePageOffset == enabled) return
        adapter?.let { if (it.size() > 0) index = getRequestedIndex(it.size()) }
        doublePageOffset = enabled
        if (adapter != null) resetAttachedPages()
    }

    fun setInterval(interval: Int) {
        if (this.interval == interval) return
        this.interval = interval
        if (adapter != null) {
            val index = getInternalCurrentIndex()
            val adapter = onDetach()
            onAttach(adapter)
            setCurrentIndex(index)
            mGalleryView.requestFill()
        }
    }

    private fun getRequestedIndex(size: Int): Int {
        var index = requestedIndex
        if (index == GalleryPageView.INVALID_INDEX) {
            index = getCurrentIndex()
            if (index == GalleryPageView.INVALID_INDEX) index = this.index
        }
        if (index < 0) return 0
        if (index >= size) return size - 1
        return index
    }

    private class ScaleState(var value: Float) {
        var pairFixedScale = value
        fun resetPair() {
            pairFixedScale = value
        }
    }

    private fun resetParameters() {
        offset = 0
        canScrollBetweenPages = false
        stopAnimationFinger = false
        resetPairTransform()
    }

    private fun resetPairTransform() {
        baseRectPrimary.setEmpty()
        baseRectSecondary.setEmpty()
        dstRectPrimary.setEmpty()
        dstRectSecondary.setEmpty()
        pairMatrix.reset()
        scaleState.resetPair()
        pairBaseScale = 1f
        pairUserScaled = false
    }

    private fun isSpread(index: Int): Boolean = DoublePagePairing.isSpread(detectedSpreads, index)
    fun getPairStart(index: Int): Int = DoublePagePairing.pairStart(doublePageMode, doublePageOffset, detectedSpreads, index)
    fun getPairSize(index: Int): Int = DoublePagePairing.pairSize(doublePageMode, doublePageOffset, detectedSpreads, adapter!!.size(), index)

    private fun cancelAllAnimations(): Boolean {
        val running = smoothScroller.isRunning() || pageFling.isRunning() || smoothScaler.isRunning()
        smoothScroller.cancel()
        pageFling.cancel()
        smoothScaler.cancel()
        return running
    }

    private fun resetAttachedPages() {
        cancelAllAnimations()
        removeProgress()
        removeErrorView()
        removeAllPages()
        resetParameters()
        mGalleryView.requestFill()
    }

    fun setMode(mode: Int) {
        if (this.mode == mode) return
        this.mode = mode
        if (adapter != null) resetAttachedPages()
    }

    private fun updatePagesScaleOffset() {
        arrayOf(previous, current, next, previousSecondary, currentSecondary, nextSecondary).forEach {
            it?.getImageView()?.setScaleOffset(scaleMode, startPosition, scaleState.value)
        }
    }

    fun setScaleMode(scaleMode: Int) {
        if (this.scaleMode == scaleMode) return
        this.scaleMode = scaleMode
        updatePagesScaleOffset()
        if (doublePageMode && adapter != null) {
            cancelAllAnimations()
            resetPairTransform()
            mGalleryView.requestFill()
        }
    }

    fun setStartPosition(startPosition: Int) {
        if (this.startPosition == startPosition) return
        this.startPosition = startPosition
        updatePagesScaleOffset()
        if (doublePageMode && adapter != null) {
            cancelAllAnimations()
            resetPairTransform()
            mGalleryView.requestFill()
        }
    }

    override fun onAttach(iterator: GalleryView.Adapter) {
        AssertUtils.assertNull("The PagerLayoutManager is attached", adapter)
        adapter = iterator
        detectedSpreads.clear()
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
        page.removeOnLoadedListener(this)
        page.getImageView().disableCustomPlace()
        mGalleryView.removeComponent(page)
        page.setVisibility(GLView.VISIBLE)
        page.setPagePosition(0)
        adapter!!.unbind(page)
        mGalleryView.releasePage(page)
    }

    private fun removeAllPages() {
        pendingPairRebind = false
        pendingCurrentPairReset = false
        previous?.let(::removePage)
        previous = null
        current?.let(::removePage)
        current = null
        next?.let(::removePage)
        next = null
        previousSecondary?.let(::removePage)
        previousSecondary = null
        currentSecondary?.let(::removePage)
        currentSecondary = null
        nextSecondary?.let(::removePage)
        nextSecondary = null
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

    private fun leftPage(): GalleryPageView? = if (mode == MODE_LEFT_TO_RIGHT) previous else next
    private fun rightPage(): GalleryPageView? = if (mode == MODE_LEFT_TO_RIGHT) next else previous

    private fun obtainPage(): GalleryPageView = mGalleryView.obtainPage().also {
        it.setVisibility(GLView.VISIBLE)
        it.setPagePosition(0)
        it.addOnLoadedListener(this)
        it.getImageView().setScaleOffset(scaleMode, startPosition, scaleState.value)
    }

    override fun onLoaded(page: GalleryPageView) {
        val adapter = adapter
        if (doublePageMode && adapter != null) {
            val image = page.getImageView()
            val index = page.getIndex()
            if (index >= 0 && image.isLoaded()) {
                val texture = image.getImageTexture()!!
                val size = adapter.size()
                val requested = if (size > 0) getRequestedIndex(size) else GalleryPageView.INVALID_INDEX
                val oldStart = if (requested >= 0) getPairStart(requested) else GalleryPageView.INVALID_INDEX
                val oldSize = if (oldStart >= 0) getPairSize(oldStart) else 1
                if (DoublePagePairing.updateSpread(detectedSpreads, index, texture.getWidth(), texture.getHeight())) {
                    pendingPairRebind = true
                    val newStart = if (requested >= 0) getPairStart(requested) else GalleryPageView.INVALID_INDEX
                    val newSize = if (newStart >= 0) getPairSize(newStart) else 1
                    if (oldStart != newStart || oldSize != newSize) pendingCurrentPairReset = true
                    mGalleryView.notifyPageStructureChanged()
                }
            }
        }
        mGalleryView.requestFill()
    }

    private fun layoutPage(page: GalleryPageView, widthSpec: Int, heightSpec: Int, left: Int, right: Int, bottom: Int) {
        page.getValidRect(tempRect)
        val oldValid = !tempRect.isEmpty
        page.measure(widthSpec, heightSpec)
        page.layout(left, 0, right, bottom)
        page.getValidRect(tempRect)
        if (!oldValid && !tempRect.isEmpty) page.getImageView().setScaleOffset(scaleMode, startPosition, scaleState.value)
    }

    private fun calculateDoublePageRects(
        primary: GalleryPageView,
        secondary: GalleryPageView?,
        rtl: Boolean,
        rectPrimary: RectF,
        rectSecondary: RectF,
        fixedScale: Float,
    ): Float {
        val primaryView = primary.getImageView()
        var secondaryView = secondary?.getImageView()
        if (isSpread(primary.getIndex()) || (secondary != null && isSpread(secondary.getIndex()))) secondaryView = null
        val primaryTexture = primaryView.getImageTexture()
        val secondaryTexture = secondaryView?.getImageTexture()
        DoublePageGeometry.layout(
            pairLayoutValues, mGalleryView.getWidth(), mGalleryView.getHeight(),
            primaryTexture?.getWidth() ?: 0, primaryTexture?.getHeight() ?: 0,
            secondaryTexture?.getWidth() ?: 0, secondaryTexture?.getHeight() ?: 0,
            rtl, scaleMode, startPosition, fixedScale, interval,
        )
        rectPrimary.set(pairLayoutValues[0], pairLayoutValues[1], pairLayoutValues[2], pairLayoutValues[3])
        rectSecondary.set(pairLayoutValues[4], pairLayoutValues[5], pairLayoutValues[6], pairLayoutValues[7])
        return pairLayoutValues[DoublePageGeometry.SCALE]
    }

    private fun updateDoublePageLayout() {
        val current = current ?: return
        if (!doublePageMode) return
        val primaryView = current.getImageView()
        tempRectF1.set(baseRectPrimary)
        tempRectF2.set(baseRectSecondary)
        val baseScale = calculateDoublePageRects(
            current,
            currentSecondary,
            mode == MODE_RIGHT_TO_LEFT,
            baseRectPrimary,
            baseRectSecondary,
            scaleState.pairFixedScale,
        )
        if (baseScale > 0) pairBaseScale = baseScale
        if (baseRectPrimary != tempRectF1 || baseRectSecondary != tempRectF2) {
            pageFling.cancel()
            smoothScaler.cancel()
            constrainPairPosition()
            if (pairUserScaled && baseScale > 0) {
                pairMatrix.getValues(matrixValues)
                scaleState.value = matrixValues[Matrix.MSCALE_X] * pairBaseScale
            }
        }
        if (!baseRectPrimary.isEmpty) {
            pairMatrix.mapRect(dstRectPrimary, baseRectPrimary)
            primaryView.setCustomPlace(dstRectPrimary)
        } else {
            dstRectPrimary.setEmpty()
            primaryView.disableCustomPlace()
        }
        val secondary = currentSecondary
        if (secondary != null) {
            val image = secondary.getImageView()
            if (!baseRectSecondary.isEmpty) {
                pairMatrix.mapRect(dstRectSecondary, baseRectSecondary)
                image.setCustomPlace(dstRectSecondary)
            } else {
                dstRectSecondary.setEmpty()
                image.disableCustomPlace()
            }
        } else {
            dstRectSecondary.setEmpty()
        }
        updatePagePairLayouts(current, secondary)
    }

    private fun getMappedPairBounds(union: RectF): Boolean {
        union.setEmpty()
        if (!baseRectPrimary.isEmpty) {
            pairMatrix.mapRect(dstRectPrimary, baseRectPrimary)
            union.set(dstRectPrimary)
        }
        if (!baseRectSecondary.isEmpty) {
            pairMatrix.mapRect(dstRectSecondary, baseRectSecondary)
            if (union.isEmpty) union.set(dstRectSecondary) else union.union(dstRectSecondary)
        }
        return !union.isEmpty
    }

    private fun constrainPairPosition(): Boolean {
        if (!getMappedPairBounds(tempRectF)) return false
        val fixX = DoublePageGeometry.correction(tempRectF.left, tempRectF.right, mGalleryView.getWidth().toFloat())
        val fixY = DoublePageGeometry.correction(tempRectF.top, tempRectF.bottom, mGalleryView.getHeight().toFloat())
        if (fixX == 0f && fixY == 0f) return false
        pairMatrix.postTranslate(fixX, fixY)
        return true
    }

    private fun adjustDoublePagePosition() {
        if (constrainPairPosition()) updateDoublePageLayout()
    }

    private fun applyPagePosition(page: GalleryPageView, position: Int) {
        if (position < 0) return
        page.setPagePosition(position)
        val width = page.getWidth()
        val height = page.getHeight()
        if (width > 0 && height > 0) {
            val bounds = page.bounds()
            page.measure(
                GLView.MeasureSpec.makeMeasureSpec(width, GLView.MeasureSpec.EXACTLY),
                GLView.MeasureSpec.makeMeasureSpec(height, GLView.MeasureSpec.EXACTLY),
            )
            page.layout(bounds.left, bounds.top, bounds.right, bounds.bottom)
        }
    }

    private fun updatePagePairLayouts(primary: GalleryPageView?, secondary: GalleryPageView?) {
        if (primary == null) return
        val pLoaded = primary.getImageView().isLoaded()
        val sLoaded = secondary?.getImageView()?.isLoaded() == true
        val sIndex = secondary?.getIndex() ?: GalleryPageView.INVALID_INDEX
        val secondarySpread = sIndex != GalleryPageView.INVALID_INDEX && isSpread(sIndex)
        val rtl = mode == MODE_RIGHT_TO_LEFT
        when {
            pLoaded && !sLoaded && secondary != null -> {
                primary.setVisibility(GLView.VISIBLE)
                applyPagePosition(primary, 0)
                secondary.setVisibility(GLView.VISIBLE)
                applyPagePosition(secondary, if (rtl) 3 else 4)
                mGalleryView.bringComponentToFront(secondary)
            }
            !pLoaded && sLoaded -> {
                primary.setVisibility(GLView.VISIBLE)
                applyPagePosition(primary, if (rtl) 4 else 3)
                secondary.setVisibility(GLView.VISIBLE)
                applyPagePosition(secondary, 0)
                mGalleryView.bringComponentToFront(primary)
            }
            else -> {
                primary.setVisibility(GLView.VISIBLE)
                secondary?.setVisibility(if (secondarySpread) GLView.GONE else GLView.VISIBLE)
            }
        }
    }

    private fun applyUnifiedLayoutToPagePair(primary: GalleryPageView?, secondary: GalleryPageView?, rtl: Boolean) {
        if (primary == null) return
        val primaryView = primary.getImageView()
        calculateDoublePageRects(primary, secondary, rtl, tempRectF1, tempRectF2, scaleState.value)
        updatePagePairLayouts(primary, secondary)
        if (!tempRectF1.isEmpty) primaryView.setCustomPlace(tempRectF1) else primaryView.disableCustomPlace()
        secondary?.getImageView()?.let {
            if (it.isLoaded() && tempRectF2.width() > 0) it.setCustomPlace(tempRectF2) else it.disableCustomPlace()
        }
    }

    override fun onFill() {
        AssertUtils.assertNotNull("The PagerLayoutManager is not attached", adapter)
        val adapter = adapter!!
        val gallery = mGalleryView
        if (pendingPairRebind) {
            val size = adapter.size()
            val requested = if (size > 0) getRequestedIndex(size) else GalleryPageView.INVALID_INDEX
            val reset = pendingCurrentPairReset
            pendingPairRebind = false
            pendingCurrentPairReset = false
            if (reset) {
                cancelAllAnimations()
                removeAllPages()
                resetParameters()
            }
            if (requested >= 0) index = getPairStart(requested)
        }

        val width = gallery.getWidth()
        val height = gallery.getHeight()
        val size = adapter.size()
        if (size == 0) {
            val error = gallery.getEmptyStr()
            removeProgress()
            removeAllPages()
            if (errorView == null) {
                errorView = gallery.obtainErrorView()
                gallery.addComponent(errorView!!)
            }
            if (error != errorStr) {
                errorStr = error
                gallery.bindErrorView(errorView!!, error)
            }
            placeCenter(errorView!!)
            return
        }
        removeProgress()
        removeErrorView()
        var index = index
        if (index < 0) {
            index = 0
        } else if (index >= size) {
            index = size - 1
        }
        if (this.index != index) {
            this.index = index
            removeAllPages()
        }
        val widthSpec = GLView.MeasureSpec.makeMeasureSpec(width, GLView.MeasureSpec.EXACTLY)
        val heightSpec = GLView.MeasureSpec.makeMeasureSpec(height, GLView.MeasureSpec.EXACTLY)
        val rtl = mode == MODE_RIGHT_TO_LEFT

        if (doublePageMode) {
            index = getPairStart(index)
            this.index = index
            if (index > 0) {
                val previousIndex = getPairStart(index - 1)
                if (previous == null || previous!!.getIndex() != previousIndex) {
                    previous?.let(::removePage)
                    previous = obtainPage()
                    gallery.addComponent(previous!!)
                    adapter.bind(previous!!, previousIndex)
                }
                if (getPairSize(previousIndex) > 1) {
                    if (previousSecondary == null || previousSecondary!!.getIndex() != previousIndex + 1) {
                        previousSecondary?.let(::removePage)
                        previousSecondary = obtainPage()
                        gallery.addComponent(previousSecondary!!)
                        adapter.bind(previousSecondary!!, previousIndex + 1)
                    }
                } else if (previousSecondary != null) {
                    removePage(previousSecondary!!)
                    previousSecondary = null
                }
            } else {
                previous?.let(::removePage)
                previous = null
                previousSecondary?.let(::removePage)
                previousSecondary = null
            }

            if (current == null || current!!.getIndex() != index) {
                current?.let(::removePage)
                current = obtainPage()
                gallery.addComponent(current!!)
                adapter.bind(current!!, index)
            }
            if (getPairSize(index) > 1) {
                if (currentSecondary == null || currentSecondary!!.getIndex() != index + 1) {
                    currentSecondary?.let(::removePage)
                    currentSecondary = obtainPage()
                    gallery.addComponent(currentSecondary!!)
                    adapter.bind(currentSecondary!!, index + 1)
                }
            } else if (currentSecondary != null) {
                removePage(currentSecondary!!)
                currentSecondary = null
            }

            val nextIndex = index + getPairSize(index)
            if (nextIndex < size) {
                if (next == null || next!!.getIndex() != nextIndex) {
                    next?.let(::removePage)
                    next = obtainPage()
                    gallery.addComponent(next!!)
                    adapter.bind(next!!, nextIndex)
                }
                if (getPairSize(nextIndex) > 1) {
                    if (nextSecondary == null || nextSecondary!!.getIndex() != nextIndex + 1) {
                        nextSecondary?.let(::removePage)
                        nextSecondary = obtainPage()
                        gallery.addComponent(nextSecondary!!)
                        adapter.bind(nextSecondary!!, nextIndex + 1)
                    }
                } else if (nextSecondary != null) {
                    removePage(nextSecondary!!)
                    nextSecondary = null
                }
            } else {
                next?.let(::removePage)
                next = null
                nextSecondary?.let(::removePage)
                nextSecondary = null
            }

            current?.setPagePosition(
                if (getPairSize(index) > 1) {
                    if (rtl) 2 else 1
                } else {
                    0
                },
            )
            currentSecondary?.setPagePosition(if (rtl) 1 else 2)
            previous?.let {
                val prevIndex = getPairStart(index - 1)
                it.setPagePosition(
                    if (getPairSize(prevIndex) > 1) {
                        if (rtl) 2 else 1
                    } else {
                        0
                    },
                )
            }
            previousSecondary?.setPagePosition(if (rtl) 1 else 2)
            next?.setPagePosition(
                if (getPairSize(nextIndex) > 1) {
                    if (rtl) 2 else 1
                } else {
                    0
                },
            )
            nextSecondary?.setPagePosition(if (rtl) 1 else 2)

            val left = leftPage()
            val right = rightPage()
            val min = if (right == null) 0 else -width - interval + 1
            val max = if (left == null) 0 else width + interval - 1
            offset = MathUtils.clamp(offset, min, max)
            val offset = offset
            current?.let { primary ->
                layoutPage(primary, widthSpec, heightSpec, offset, offset + width, height)
                currentSecondary?.let { layoutPage(it, widthSpec, heightSpec, offset, offset + width, height) }
                updateDoublePageLayout()
            }
            val prevOffset = if (rtl) offset + width + interval else offset - width - interval
            val nextOffset = if (rtl) offset - width - interval else offset + width + interval
            previous?.let { primary ->
                layoutPage(primary, widthSpec, heightSpec, prevOffset, prevOffset + width, height)
                previousSecondary?.let { layoutPage(it, widthSpec, heightSpec, prevOffset, prevOffset + width, height) }
                applyUnifiedLayoutToPagePair(primary, previousSecondary, rtl)
            }
            next?.let { primary ->
                layoutPage(primary, widthSpec, heightSpec, nextOffset, nextOffset + width, height)
                nextSecondary?.let { layoutPage(it, widthSpec, heightSpec, nextOffset, nextOffset + width, height) }
                applyUnifiedLayoutToPagePair(primary, nextSecondary, rtl)
            }
        } else {
            previousSecondary?.let(::removePage)
            previousSecondary = null
            currentSecondary?.let(::removePage)
            currentSecondary = null
            nextSecondary?.let(::removePage)
            nextSecondary = null
            if (current == null) {
                current = obtainPage()
                gallery.addComponent(current!!)
                adapter.bind(current!!, index)
            }
            if (previous == null && index > 0) {
                previous = obtainPage()
                gallery.addComponent(previous!!)
                adapter.bind(previous!!, index - 1)
            } else if (previous != null && index == 0) {
                removePage(previous!!)
                previous = null
            }
            if (next == null && index < size - 1) {
                next = obtainPage()
                gallery.addComponent(next!!)
                adapter.bind(next!!, index + 1)
            } else if (next != null && index == size - 1) {
                removePage(next!!)
                next = null
            }
            val left = leftPage()
            val right = rightPage()
            val min = if (right == null) 0 else -width - interval + 1
            val max = if (left == null) 0 else width + interval - 1
            offset = MathUtils.clamp(offset, min, max)
            val offset = offset
            current?.let {
                it.setPagePosition(0)
                layoutPage(it, widthSpec, heightSpec, offset, width + offset, height)
            }
            left?.let {
                it.setPagePosition(0)
                layoutPage(it, widthSpec, heightSpec, -interval - width + offset, -interval + offset, height)
            }
            right?.let {
                it.setPagePosition(0)
                layoutPage(it, widthSpec, heightSpec, width + interval + offset, width + interval + width + offset, height)
            }
        }
    }

    override fun onDown() {
        stopAnimationFinger = cancelAllAnimations()
    }

    override fun onUp() {
        if (current == null) return
        if (offset != 0) {
            val width = mGalleryView.getWidth()
            val dx = when {
                offset >= interval && leftPage() != null -> offset - width - interval
                offset <= -interval && rightPage() != null -> offset + width + interval
                else -> offset
            }
            val pageDelta = 7 * Math.abs(offset).toFloat() / (width + interval)
            val duration = ((pageDelta + 1) * 100).toInt()
            smoothScroller.startSmoothScroll(dx, duration)
        }
    }

    private fun pagePrevious(preserveRequestedIndex: Boolean) {
        if (index <= 0) return
        if (doublePageMode) {
            resetPairTransform()
            val jump = getPairSize(getPairStart(index - 1))
            index -= jump
            if (index < 0) index = 0
            if (!preserveRequestedIndex) requestedIndex = index
            nextSecondary?.let(::removePage)
            next?.let(::removePage)
            next = current
            nextSecondary = currentSecondary
            current = previous
            currentSecondary = previousSecondary
            previous = null
            previousSecondary = null
            if (index > 0) {
                val prevIndex = getPairStart(index - 1)
                if (prevIndex >= 0) {
                    previous = obtainPage()
                    mGalleryView.addComponent(previous!!)
                    adapter!!.bind(previous!!, prevIndex)
                    if (getPairSize(prevIndex) > 1) {
                        previousSecondary = obtainPage()
                        mGalleryView.addComponent(previousSecondary!!)
                        adapter!!.bind(previousSecondary!!, prevIndex + 1)
                    }
                }
            }
        } else {
            index--
            if (!preserveRequestedIndex) requestedIndex = index
            next?.let(::removePage)
            next = current
            current = previous
            previous = null
            if (index > 0) {
                previous = obtainPage()
                mGalleryView.addComponent(previous!!)
                adapter!!.bind(previous!!, index - 1)
            }
        }
    }

    private fun pageNext(preserveRequestedIndex: Boolean) {
        val adapter = adapter!!
        val size = adapter.size()
        if (index >= size - 1) return
        if (doublePageMode) {
            resetPairTransform()
            index += getPairSize(index)
            if (index >= size) index = getPairStart(size - 1)
            if (!preserveRequestedIndex) requestedIndex = index
            previous?.let(::removePage)
            previousSecondary?.let(::removePage)
            previous = current
            previousSecondary = currentSecondary
            current = next
            currentSecondary = nextSecondary
            next = null
            nextSecondary = null
            if (index + getPairSize(index) < size) {
                val nextIndex = index + getPairSize(index)
                next = obtainPage()
                mGalleryView.addComponent(next!!)
                adapter.bind(next!!, nextIndex)
                if (nextIndex + 1 < size && getPairSize(nextIndex) > 1) {
                    nextSecondary = obtainPage()
                    mGalleryView.addComponent(nextSecondary!!)
                    adapter.bind(nextSecondary!!, nextIndex + 1)
                }
            }
        } else {
            index++
            if (!preserveRequestedIndex) requestedIndex = index
            previous?.let(::removePage)
            previous = current
            current = next
            next = null
            if (index < size - 1) {
                next = obtainPage()
                mGalleryView.addComponent(next!!)
                adapter.bind(next!!, index + 1)
            }
        }
    }

    private fun pageLeft() {
        if (mode == MODE_LEFT_TO_RIGHT) pagePrevious(false) else pageNext(false)
    }

    private fun pageRight() {
        if (mode == MODE_LEFT_TO_RIGHT) pageNext(false) else pagePrevious(false)
    }

    private fun scrollBetweenPages(dx: Int): Int {
        val left = leftPage()
        val right = rightPage()
        val width = mGalleryView.getWidth()
        val remain: Int
        if (dx < 0) {
            val limit = if (left == null) 0 else width + interval
            if (dx > offset - limit) {
                remain = 0
                offset -= dx
            } else {
                if (left != null) pageLeft()
                remain = dx + limit - offset
                offset = 0
            }
        } else {
            val limit = if (right == null) 0 else -width - interval
            if (dx < offset - limit) {
                remain = 0
                offset -= dx
            } else {
                if (right != null) pageRight()
                remain = dx + limit - offset
                offset = 0
            }
        }
        return remain
    }

    fun scrollInternal(dx: Float, dy: Float) {
        if (current == null) return
        var needFill = false
        var canImageScroll = true
        var remainX = dx.toInt()
        var remainY = dy.toInt()
        if (mGalleryView.isFirstScroll()) {
            canScrollBetweenPages = Math.abs(dx) > Math.abs(dy) * 1.5
        }
        while (remainX != 0 || remainY != 0) {
            if (offset == 0 && canImageScroll) {
                if (doublePageMode) {
                    if (getMappedPairBounds(tempRectF)) {
                        pairMatrix.postTranslate((-remainX).toFloat(), (-remainY).toFloat())
                        getMappedPairBounds(tempRectF)
                        val width = mGalleryView.getWidth()
                        val height = mGalleryView.getHeight()
                        val fixX = DoublePageGeometry.correction(tempRectF.left, tempRectF.right, width.toFloat())
                        val fixY = DoublePageGeometry.correction(tempRectF.top, tempRectF.bottom, height.toFloat())
                        val overflowsX = tempRectF.width() > width
                        val overflowsY = tempRectF.height() > height
                        pairMatrix.postTranslate(fixX, fixY)
                        updateDoublePageLayout()
                        if (overflowsX) remainX = fixX.toInt()
                        remainY = if (overflowsY) fixY.toInt() else 0
                    } else {
                        remainY = 0
                    }
                } else {
                    val remain = IntArray(2)
                    current!!.getImageView().scroll(remainX, remainY, remain)
                    remainX = remain[0]
                    remainY = remain[1]
                }
                canImageScroll = false
            } else if (remainX == 0 ||
                (leftPage() == null && offset == 0 && remainX < 0) ||
                (rightPage() == null && offset == 0 && remainX > 0)
            ) {
                remainX = 0
                remainY = 0
            } else if (canScrollBetweenPages) {
                remainX = scrollBetweenPages(remainX)
                canImageScroll = true
                needFill = true
            } else {
                remainX = 0
                remainY = 0
            }
        }
        if (needFill) mGalleryView.requestFill()
    }

    override fun onScroll(dx: Float, dy: Float, totalX: Float, totalY: Float, x: Float, y: Float) {
        scrollInternal(dx, dy)
    }

    override fun onFling(velocityX: Float, velocityY: Float) {
        val current = current ?: return
        if (offset != 0) return
        if (doublePageMode) {
            val width = mGalleryView.getWidth()
            val height = mGalleryView.getHeight()
            if (!getMappedPairBounds(tempRectF) || !DoublePageGeometry.hasScrollableBounds(
                    tempRectF.left,
                    tempRectF.top,
                    tempRectF.right,
                    tempRectF.bottom,
                    width,
                    height,
                )
            ) {
                return
            }
            var minX = 0
            var maxX = 0
            var minY = 0
            var maxY = 0
            if (tempRectF.width() > width) {
                minX = (width - tempRectF.right).toInt()
                maxX = (-tempRectF.left).toInt()
            }
            if (tempRectF.height() > height) {
                minY = (height - tempRectF.bottom).toInt()
                maxY = (-tempRectF.top).toInt()
            }
            if (minX == 0 && maxX == 0 && minY == 0 && maxY == 0) return
            pageFling.startFling(velocityX.toInt(), minX, maxX, velocityY.toInt(), minY, maxY)
            return
        }
        val image = current.getImageView()
        if (!image.isLoaded() || !image.canFling()) return
        pageFling.startFling(
            velocityX.toInt(),
            image.getMinDx(),
            image.getMaxDx(),
            velocityY.toInt(),
            image.getMinDy(),
            image.getMaxDy(),
        )
    }

    override fun canScale(): Boolean = current != null && offset == 0 &&
        (current!!.getImageView().isLoaded() || (doublePageMode && currentSecondary?.getImageView()?.isLoaded() == true))

    override fun onScale(focusX: Float, focusY: Float, scale: Float) {
        if (doublePageMode) {
            if (!canScale()) return
            if (baseRectPrimary.isEmpty && baseRectSecondary.isEmpty) updateDoublePageLayout()
            if (baseRectPrimary.isEmpty && baseRectSecondary.isEmpty) return
            pairMatrix.getValues(matrixValues)
            val currentScale = matrixValues[Matrix.MSCALE_X]
            val targetScale = MathUtils.clamp(currentScale * scale, SCALE_MIN / pairBaseScale, SCALE_MAX / pairBaseScale)
            val factor = targetScale / currentScale
            pairUserScaled = true
            pairMatrix.postScale(factor, factor, focusX, focusY)
            updateDoublePageLayout()
            adjustDoublePagePosition()
            pairMatrix.getValues(matrixValues)
            scaleState.value = matrixValues[Matrix.MSCALE_X] * pairBaseScale
            return
        }
        var page = findPageByIndex(getIndexUnder(focusX, focusY))
        if (page == null || !page.getImageView().isLoaded()) {
            page = current
            if (page == null || !page.getImageView().isLoaded()) return
        }
        page.getImageView().scale(focusX, focusY, scale)
        scaleState.value = page.getImageView().getScale()
    }

    override fun onUpdateAnimation(time: Long): Boolean {
        var invalidate = smoothScroller.calculate(time)
        invalidate = pageFling.calculate(time) or invalidate
        invalidate = smoothScaler.calculate(time) or invalidate
        if (invalidate) mGalleryView.requestFill()
        return invalidate
    }

    override fun onDataChanged() {
        AssertUtils.assertNotNull("The PagerLayoutManager is not attached", adapter)
        cancelAllAnimations()
        removeProgress()
        removeErrorView()
        removeAllPages()
        detectedSpreads.clear()
        resetParameters()
        mGalleryView.requestFill()
    }

    override fun onPageLeft() {
        val adapter = adapter ?: return
        if (adapter.size() <= 0 || current == null) return
        val nextIndex = if (mode == MODE_LEFT_TO_RIGHT) {
            if (doublePageMode) getPairStart(index - 1) else index - 1
        } else {
            if (doublePageMode) index + getPairSize(index) else index + 1
        }
        if (nextIndex >= 0 && nextIndex < adapter.size()) setCurrentIndex(nextIndex)
    }

    override fun onPageRight() {
        val adapter = adapter ?: return
        if (adapter.size() <= 0 || current == null) return
        val nextIndex = if (mode == MODE_LEFT_TO_RIGHT) {
            if (doublePageMode) index + getPairSize(index) else index + 1
        } else {
            if (doublePageMode) getPairStart(index - 1) else index - 1
        }
        if (nextIndex >= 0 && nextIndex < adapter.size()) setCurrentIndex(nextIndex)
    }

    override fun isTapOrPressDisable(): Boolean = stopAnimationFinger

    override fun findPageByIndex(index: Int): GalleryPageView? {
        if (current?.getIndex() == index) return current
        if (previous?.getIndex() == index) return previous
        if (next?.getIndex() == index) return next
        if (currentSecondary?.getIndex() == index) return currentSecondary
        if (previousSecondary?.getIndex() == index) return previousSecondary
        if (nextSecondary?.getIndex() == index) return nextSecondary
        return null
    }

    override fun getCurrentIndex(): Int = current?.getIndex() ?: GalleryPageView.INVALID_INDEX

    override fun setCurrentIndex(index: Int) {
        val gallery = mGalleryView
        val size = adapter!!.size()
        if (size <= 0 || index < 0 || index >= size) return
        requestedIndex = index
        if (!doublePageMode && index == this.index) return
        val target = if (doublePageMode) getPairStart(index) else index
        if (target == this.index) return
        val connected = if (doublePageMode) {
            target == this.index + getPairSize(this.index) ||
                (this.index > 0 && target == getPairStart(this.index - 1))
        } else {
            target == this.index - 1 || target == this.index + 1
        }
        cancelAllAnimations()
        resetParameters()
        if (connected && current != null) {
            if (target < this.index) pagePrevious(true) else pageNext(true)
        } else {
            this.index = target
            removeProgress()
            removeErrorView()
            removeAllPages()
        }
        gallery.requestFill()
    }

    override fun getIndexUnder(x: Float, y: Float): Int {
        if (doublePageMode) {
            val current = current
            if (current != null) {
                val localX = x - current.bounds().left
                val localY = y - current.bounds().top
                if (dstRectPrimary.contains(localX, localY)) return current.getIndex()
                if (currentSecondary != null && dstRectSecondary.contains(localX, localY)) return currentSecondary!!.getIndex()
            }
            return GalleryPageView.INVALID_INDEX
        }
        val intX = x.toInt()
        val intY = y.toInt()
        val current = current
        val previous = previous
        val next = next
        return when {
            current != null && current.bounds().contains(intX, intY) -> current.getIndex()
            previous != null && previous.bounds().contains(intX, intY) -> previous.getIndex()
            next != null && next.bounds().contains(intX, intY) -> next.getIndex()
            else -> GalleryPageView.INVALID_INDEX
        }
    }

    override fun onDoubleTapConfirmed(x: Float, y: Float) {
        if (doublePageMode) {
            pairMatrix.getValues(matrixValues)
            val currentScale = matrixValues[Matrix.MSCALE_X]
            if (baseRectPrimary.isEmpty && baseRectSecondary.isEmpty) return
            val width = mGalleryView.getWidth()
            val height = mGalleryView.getHeight()
            tempRectF.set(baseRectPrimary)
            if (tempRectF.isEmpty) {
                tempRectF.set(baseRectSecondary)
            } else if (!baseRectSecondary.isEmpty) {
                tempRectF.union(baseRectSecondary)
            }
            val totalW = tempRectF.width()
            val totalH = tempRectF.height()
            var fitW = if (totalW > 0) width.toFloat() / totalW else 1f
            var fitH = if (totalH > 0) height.toFloat() / totalH else 1f
            if (Math.abs(fitW - 1f) < 0.05f) fitW = 1f
            if (Math.abs(fitH - 1f) < 0.05f) fitH = 1f
            val maxFit = Math.max(fitW, fitH)
            val raw = floatArrayOf(
                MathUtils.clamp(1f / pairBaseScale, SCALE_MIN / pairBaseScale, SCALE_MAX / pairBaseScale),
                MathUtils.clamp(fitW, SCALE_MIN / pairBaseScale, SCALE_MAX / pairBaseScale),
                MathUtils.clamp(fitH, SCALE_MIN / pairBaseScale, SCALE_MAX / pairBaseScale),
                MathUtils.clamp(maxFit * 2, SCALE_MIN / pairBaseScale, SCALE_MAX / pairBaseScale),
            )
            Arrays.sort(raw)
            var count = 1
            for (i in 1 until 4) {
                if (raw[i] - raw[count - 1] > 0.01f) raw[count++] = raw[i]
            }
            val scales = Arrays.copyOf(raw, count)
            var endScale = scales[0]
            for (value in scales) {
                if (currentScale < value - 0.01f) {
                    endScale = value
                    break
                }
            }
            if (Math.abs(endScale - currentScale) < 0.01f) return
            smoothScaler.startSmoothScaler(x, y, currentScale, endScale, 300, null)
            return
        }
        val page = findPageByIndex(getIndexUnder(x, y))
        if (page == null || !page.getImageView().isLoaded()) return
        val scales = FloatArray(4)
        val image = page.getImageView()
        image.getScaleDefault(scales)
        val scale = image.getScale()
        var endScale = scales[0]
        for (value in scales) {
            if (scale < value - 0.01f) {
                endScale = value
                break
            }
        }
        smoothScaler.startSmoothScaler(x, y, scale, endScale, 300, page)
    }

    override fun getInternalCurrentIndex(): Int {
        val adapter = adapter
        if (adapter != null && adapter.size() > 0) return getRequestedIndex(adapter.size())
        val currentIndex = getCurrentIndex()
        return if (currentIndex == GalleryPageView.INVALID_INDEX) index else currentIndex
    }

    private inner class SmoothScroller : Animation() {
        private var dx = 0
        private var lastX = 0

        init {
            setInterpolator(SMOOTH_SCROLLER_INTERPOLATOR)
        }

        fun startSmoothScroll(dx: Int, duration: Int) {
            this.dx = dx
            lastX = 0
            setDuration(duration.toLong())
            start()
            mGalleryView.invalidate()
        }

        override fun onCalculate(progress: Float) {
            val x = (dx * progress).toInt()
            var offsetX = x - lastX
            while (offsetX != 0) {
                val oldOffsetX = offsetX
                offsetX = scrollBetweenPages(offsetX)
                if (offsetX == oldOffsetX) {
                    break
                } else {
                    mGalleryView.requestFill()
                }
            }
            lastX = x
        }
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
            if (offsetX != 0 || offsetY != 0) {
                if (doublePageMode) {
                    scrollInternal((-offsetX).toFloat(), (-offsetY).toFloat())
                } else {
                    current?.getImageView()?.scroll(-offsetX, -offsetY, IntArray(2))
                }
            }
            lastX = x
            lastY = y
        }
    }

    private inner class SmoothScaler : Animation() {
        private var focusX = 0f
        private var focusY = 0f
        private var startScale = 0f
        private var endScale = 0f
        private var lastScale = 0f
        private var target: GalleryPageView? = null

        init {
            setInterpolator(AnimationUtils.FAST_SLOW_INTERPOLATOR)
        }

        fun startSmoothScaler(focusX: Float, focusY: Float, startScale: Float, endScale: Float, duration: Int, target: GalleryPageView?) {
            this.focusX = focusX
            this.focusY = focusY
            this.startScale = startScale
            this.endScale = endScale
            lastScale = startScale
            this.target = target
            setDuration(duration.toLong())
            start()
            mGalleryView.invalidate()
        }

        override fun onCalculate(progress: Float) {
            val scale = MathUtils.lerp(startScale, endScale, progress)
            if (doublePageMode) {
                val factor = scale / lastScale
                pairUserScaled = true
                pairMatrix.postScale(factor, factor, focusX, focusY)
                updateDoublePageLayout()
                adjustDoublePagePosition()
                lastScale = scale
                scaleState.value = scale * pairBaseScale
                return
            }
            val target = target ?: return
            target.getImageView().scale(focusX, focusY, scale / lastScale)
            lastScale = scale
            scaleState.value = scale
        }
    }

    companion object {
        const val MODE_LEFT_TO_RIGHT = 0
        const val MODE_RIGHT_TO_LEFT = 1
        private const val SCALE_MIN = 0.1f
        private const val SCALE_MAX = 10f
        private val SMOOTH_SCROLLER_INTERPOLATOR = Interpolator {
            val t = it - 1f
            t * t * t * t * t + 1f
        }
    }
}
