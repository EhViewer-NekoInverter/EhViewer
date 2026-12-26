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
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.view.MotionEvent
import androidx.annotation.IntDef
import com.hippo.glview.glrenderer.BasicTexture
import com.hippo.glview.glrenderer.GLCanvas
import com.hippo.glview.glrenderer.StringTexture
import com.hippo.glview.image.ImageMovableTextTexture
import com.hippo.glview.util.GalleryUtils
import com.hippo.glview.view.AnimationTime
import com.hippo.glview.view.GLRootView
import com.hippo.glview.view.GLView
import com.hippo.glview.widget.GLTextureView
import com.hippo.yorozuya.MathUtils
import com.hippo.yorozuya.Pool
import java.util.concurrent.atomic.AtomicInteger

class GalleryView private constructor(builder: Builder) : GLView(), GestureRecognizer.Listener {
    private val context = builder.context
    private var adapter: Adapter? = builder.adapter.also { it.setGalleryView(this) }
    private val listener = builder.listener
    private val gestureRecognizer = GestureRecognizer(context, this)
    private val pagePool = Pool<GalleryPageView>(5)
    private val pageMinHeight = builder.pageMinHeight
    private val pageInfoInterval = builder.pageInfoInterval
    private val progressColor = builder.progressColor
    private val progressSize = builder.progressSize
    private val pageTextColor = builder.pageTextColor
    private val pageTextSize = builder.pageTextSize
    private val pageTextTypeface = builder.pageTextTypeface
    private val errorTextSize = builder.errorTextSize
    private val errorTextColor = builder.errorTextColor
    private val emptyString = builder.emptyString
    private val leftArea = Rect()
    private val rightArea = Rect()
    private val menuArea = Rect()
    private val sliderArea = Rect()
    private val pendingMethods = ArrayList<() -> Unit>(5)
    private val dispatchingMethods = ArrayList<() -> Unit>(5)
    private val currentIndex = AtomicInteger(GalleryPageView.INVALID_INDEX)
    private var currentEndIndex = GalleryPageView.INVALID_INDEX
    private var pageTextTexture: ImageMovableTextTexture? = null
    private var pagerLayoutManager: PagerLayoutManager? = null
    private var scrollLayoutManager: ScrollLayoutManager? = null
    private var layoutManager: LayoutManager? = null
    private var errorViewCache: GLTextureView? = null
    private var pagerInterval = builder.pagerInterval
    private var scrollInterval = builder.scrollInterval
    private var enableRequestFill = true
    private var requestFill = false
    private var willFill = false
    private var pageStructureChanged = false
    private var scaling = false
    private var scrolling = false
    private var firstScroll = false
    private var currentLayoutMode = builder.layoutMode
    private var scaleMode = builder.scaleMode
    private var startPosition = builder.startPosition
    private var index = MathUtils.clamp(builder.startPage, 0, Int.MAX_VALUE)
    private var doublePageOffset = builder.doublePageOffset
    private var doublePageEnabled = builder.doublePageEnabled

    var layoutMode: Int
        get() = currentLayoutMode
        set(value) {
            postMethod { setLayoutModeInternal(value) }
        }

    init {
        backgroundColor = builder.backgroundColor
    }

    private fun ensurePagerLayoutManager(): PagerLayoutManager = pagerLayoutManager ?: PagerLayoutManager(
        context,
        this,
        scaleMode,
        startPosition,
        1f,
        pagerInterval,
    ).also {
        it.setDoublePageOffset(doublePageOffset)
        it.setDoublePageMode(doublePageEnabled)
        pagerLayoutManager = it
    }

    private fun ensureScrollLayoutManager(): ScrollLayoutManager = scrollLayoutManager ?: ScrollLayoutManager(context, this, scrollInterval).also {
        scrollLayoutManager = it
    }

    private fun attachLayoutManager() {
        if (layoutManager != null) return
        when (currentLayoutMode) {
            LAYOUT_LEFT_TO_RIGHT, LAYOUT_RIGHT_TO_LEFT -> {
                val manager = ensurePagerLayoutManager()
                manager.setMode(if (currentLayoutMode == LAYOUT_LEFT_TO_RIGHT) PagerLayoutManager.MODE_LEFT_TO_RIGHT else PagerLayoutManager.MODE_RIGHT_TO_LEFT)
                manager.onAttach(requireNotNull(adapter))
                manager.setCurrentIndex(index)
                adapter = null
                layoutManager = manager
            }
            LAYOUT_TOP_TO_BOTTOM -> {
                val manager = ensureScrollLayoutManager()
                manager.onAttach(requireNotNull(adapter))
                manager.setCurrentIndex(index)
                adapter = null
                layoutManager = manager
            }
        }
        requestFill()
    }

    private fun detachLayoutManager() {
        val manager = layoutManager ?: return
        index = manager.getInternalCurrentIndex()
        adapter = manager.onDetach()
        layoutManager = null
    }

    private fun onAttachToRootInternal() {
        if (pageTextTexture == null) {
            pageTextTexture = ImageMovableTextTexture.create(pageTextTypeface, pageTextSize, pageTextColor, "0123456789".toCharArray())
        }
        attachLayoutManager()
    }

    override fun onAttachToRoot(root: GLRootView?) {
        super.onAttachToRoot(root)
        postMethod { onAttachToRootInternal() }
    }

    override fun onDetachFromRoot() {
        detachLayoutManager()
        pageTextTexture?.recycle()
        pageTextTexture = null
        super.onDetachFromRoot()
    }

    override fun requestLayout() = requestFill()

    fun requestFill() {
        if (enableRequestFill) {
            requestFill = true
            if (!willFill) invalidate()
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        gestureRecognizer.onTouchEvent(event)
        return true
    }

    fun getEmptyStr(): String = emptyString

    fun isFirstScroll(): Boolean {
        val first = firstScroll
        firstScroll = false
        return first
    }

    private fun postMethod(action: () -> Unit) {
        synchronized(this) { pendingMethods.add(action) }
        invalidate()
    }

    fun setCurrentPage(page: Int) = postMethod {
        val manager = layoutManager
        if (manager != null) manager.setCurrentIndex(page) else index = page
    }

    fun pageLeft() = postMethod { layoutManager?.onPageLeft() }
    fun pageRight() = postMethod { layoutManager?.onPageRight() }
    fun setScaleMode(mode: Int) = postMethod {
        scaleMode = mode
        pagerLayoutManager?.setScaleMode(mode)
    }
    fun setStartPosition(position: Int) = postMethod {
        startPosition = position
        pagerLayoutManager?.setStartPosition(position)
    }
    fun setPagerInterval(interval: Int) = postMethod {
        pagerInterval = interval
        pagerLayoutManager?.setInterval(interval)
    }
    fun setScrollInterval(interval: Int) = postMethod {
        scrollInterval = interval
        scrollLayoutManager?.setInterval(interval)
    }
    fun setDoublePageEnabled(enabled: Boolean) = postMethod {
        doublePageEnabled = enabled
        pagerLayoutManager?.setDoublePageMode(enabled)
    }
    fun setDoublePageOffset(offset: Boolean) = postMethod {
        doublePageOffset = offset
        pagerLayoutManager?.setDoublePageOffset(offset)
    }

    override fun onSingleTapUp(x: Float, y: Float): Boolean {
        postMethod {}
        return true
    }
    override fun onSingleTapConfirmed(x: Float, y: Float): Boolean {
        postMethod { onSingleTapConfirmedInternal(x, y) }
        return true
    }
    override fun onDoubleTap(x: Float, y: Float): Boolean {
        postMethod {}
        return true
    }
    override fun onDoubleTapConfirmed(x: Float, y: Float): Boolean {
        postMethod { if (!scaling) layoutManager?.onDoubleTapConfirmed(x, y) }
        return true
    }
    override fun onLongPress(x: Float, y: Float) {
        if (layoutManager?.isTapOrPressDisable() == true) return
        postMethod {
            if (!scaling) {
                val pageIndex = layoutManager?.getIndexUnder(x, y) ?: GalleryPageView.INVALID_INDEX
                if (pageIndex != GalleryPageView.INVALID_INDEX) listener?.onLongPressPage(pageIndex)
            }
        }
    }
    override fun onScroll(dx: Float, dy: Float, totalX: Float, totalY: Float, x: Float, y: Float): Boolean {
        postMethod {
            if (!scaling) {
                scrolling = true
                layoutManager?.onScroll(dx, dy, totalX, totalY, x, y)
            }
        }
        return true
    }
    override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
        postMethod { layoutManager?.onFling(velocityX, velocityY) }
        return true
    }
    override fun onScaleBegin(focusX: Float, focusY: Float): Boolean {
        postMethod { onScaleInternal(focusX, focusY, 1f) }
        return true
    }
    override fun onScale(focusX: Float, focusY: Float, scale: Float): Boolean {
        postMethod { onScaleInternal(focusX, focusY, scale) }
        return true
    }
    override fun onScaleEnd() = postMethod {}
    override fun onDown(x: Float, y: Float) = postMethod {
        scaling = false
        scrolling = false
        firstScroll = true
        layoutManager?.onDown()
    }
    override fun onUp() = postMethod { layoutManager?.onUp() }
    override fun onPointerDown(x: Float, y: Float) = postMethod {
        if (!scrolling && layoutManager?.canScale() == true) scaling = true
    }
    override fun onPointerUp() = postMethod {}

    override fun onLayout(changeSize: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        requestFill = requestFill || changeSize
        fill()
        if (changeSize) {
            val width = right - left
            val height = bottom - top
            leftArea.set(0, 0, (width * (1f / 3f)).toInt(), (height * 1f).toInt())
            rightArea.set((width * (2f / 3f)).toInt(), 0, (width * 1f).toInt(), (height * 1f).toInt())
            menuArea.set((width * (1f / 3f)).toInt(), 0, (width * (2f / 3f)).toInt(), (height * 0.5f).toInt())
            sliderArea.set((width * (1f / 3f)).toInt(), (height * 0.5f).toInt(), (width * (2f / 3f)).toInt(), (height * 1f).toInt())
        }
    }

    fun onDataChanged() {
        GalleryUtils.assertInRenderThread()
        layoutManager?.onDataChanged()
    }

    private fun findPageUnder(x: Float, y: Float): GalleryPageView? {
        for (i in componentCount - 1 downTo 0) {
            val view = getComponent(i)
            if (view is GalleryPageView && view.visibility == VISIBLE &&
                view.bounds.contains(x.toInt(), y.toInt()) &&
                view.isError() && view.isUnderInfo(x - view.bounds.left, y - view.bounds.top)
            ) {
                return view
            }
        }
        return null
    }

    fun notifyPageStructureChanged() {
        pageStructureChanged = true
        requestFill()
    }

    fun bringComponentToFront(view: GLView) {
        val count = componentCount
        if (count > 0 && getComponent(count - 1) !== view) {
            removeComponent(view)
            addComponent(view)
        }
    }

    private fun onSingleTapConfirmedInternal(x: Float, y: Float) {
        val manager = layoutManager ?: return
        if (manager.isTapOrPressDisable()) return
        val page = findPageUnder(x, y)
        if (page != null && page.getIndex() != GalleryPageView.INVALID_INDEX &&
            page.isError() && page.isUnderInfo(x - page.bounds.left, y - page.bounds.top)
        ) {
            listener?.onTapErrorText(page.getIndex())
        } else if (sliderArea.contains(x.toInt(), y.toInt())) {
            listener?.onTapSliderArea()
        } else if (menuArea.contains(x.toInt(), y.toInt())) {
            listener?.onTapMenuArea()
        } else if (leftArea.contains(x.toInt(), y.toInt())) {
            manager.onPageLeft()
        } else if (rightArea.contains(x.toInt(), y.toInt())) {
            manager.onPageRight()
        }
    }

    private fun onScaleInternal(focusX: Float, focusY: Float, scale: Float) {
        if (scrolling || layoutManager?.canScale() == false) return
        scaling = true
        layoutManager?.onScale(focusX, focusY, scale)
    }

    private fun setLayoutModeInternal(mode: Int) {
        if (currentLayoutMode == mode) return
        currentLayoutMode = mode
        val manager = layoutManager ?: return
        when (mode) {
            LAYOUT_LEFT_TO_RIGHT, LAYOUT_RIGHT_TO_LEFT -> {
                val pager = ensurePagerLayoutManager()
                pager.setMode(if (mode == LAYOUT_LEFT_TO_RIGHT) PagerLayoutManager.MODE_LEFT_TO_RIGHT else PagerLayoutManager.MODE_RIGHT_TO_LEFT)
                if (manager !== pager) {
                    val current = manager.getInternalCurrentIndex()
                    pager.onAttach(manager.onDetach())
                    pager.setCurrentIndex(current)
                    layoutManager = pager
                }
            }
            LAYOUT_TOP_TO_BOTTOM -> {
                val scroll = ensureScrollLayoutManager()
                val current = manager.getInternalCurrentIndex()
                scroll.onAttach(manager.onDetach())
                scroll.setCurrentIndex(current)
                layoutManager = scroll
            }
        }
        requestFill()
    }

    fun forceFill() {
        requestFill = true
        fill()
    }

    private fun fill() {
        GalleryUtils.assertInRenderThread()
        if (!requestFill) return
        pageStructureChanged = false
        enableRequestFill = false
        layoutManager?.onFill()
        enableRequestFill = true
        requestFill = pageStructureChanged
        if (requestFill) invalidate()
    }

    private fun dispatchMethods() {
        synchronized(this) {
            if (pendingMethods.isEmpty()) return
            dispatchingMethods.addAll(pendingMethods)
            pendingMethods.clear()
        }
        for (action in dispatchingMethods) action()
        dispatchingMethods.clear()
    }

    override fun render(canvas: GLCanvas) {
        willFill = true
        val oldIndex = currentIndex.get()
        val oldEnd = currentEndIndex
        dispatchMethods()
        if (layoutManager?.onUpdateAnimation(AnimationTime.now) == true) invalidate()
        fill()
        willFill = false
        super.render(canvas)
        val newIndex = layoutManager?.getCurrentIndex() ?: GalleryPageView.INVALID_INDEX
        currentIndex.lazySet(newIndex)
        var pairSize = 1
        if (newIndex >= 0 && layoutManager === pagerLayoutManager) {
            pairSize = requireNotNull(pagerLayoutManager).getPairSize(newIndex)
        }
        currentEndIndex = currentRangeEnd(newIndex, pairSize)
        if (currentRangeChanged(oldIndex, oldEnd, newIndex, currentEndIndex)) listener?.onUpdateCurrentIndex(newIndex, currentEndIndex)
    }

    fun findPageByIndex(id: Int): GalleryPageView? = layoutManager?.findPageByIndex(id)

    fun obtainPage(): GalleryPageView = pagePool.pop() ?: GalleryPageView(
        pageTextTexture,
        progressColor,
        backgroundColor,
        progressSize,
        pageMinHeight,
        pageInfoInterval,
    )

    fun releasePage(page: GalleryPageView) = pagePool.push(page)

    fun obtainErrorView(): GLTextureView = errorViewCache?.also { errorViewCache = null } ?: GLTextureView()

    fun unbindErrorView(view: GLTextureView) {
        val texture = view.texture
        if (texture != null) {
            view.texture = null
            if (texture is BasicTexture) texture.recycle()
        }
    }

    /** Shows [error] wrapped to [availableWidth] pixels, which defaults to the width of this view. */
    fun bindErrorView(view: GLTextureView, error: String, availableWidth: Int = width) {
        unbindErrorView(view)
        val maxWidth = if (availableWidth > 0) availableWidth - 2 * errorTextSize else Int.MAX_VALUE
        view.texture = StringTexture.newInstance(error, errorTextSize.toFloat(), errorTextColor, maxWidth)
    }

    fun releaseErrorView(view: GLTextureView) {
        unbindErrorView(view)
        errorViewCache = view
    }

    @IntDef(LAYOUT_LEFT_TO_RIGHT, LAYOUT_RIGHT_TO_LEFT, LAYOUT_TOP_TO_BOTTOM)
    @Retention(AnnotationRetention.SOURCE)
    annotation class LayoutMode

    @IntDef(SCALE_ORIGIN, SCALE_FIT_WIDTH, SCALE_FIT_HEIGHT, SCALE_FIT, SCALE_FIXED)
    @Retention(AnnotationRetention.SOURCE)
    annotation class ScaleMode

    @IntDef(START_POSITION_TOP_LEFT, START_POSITION_TOP_RIGHT, START_POSITION_BOTTOM_LEFT, START_POSITION_BOTTOM_RIGHT, START_POSITION_CENTER)
    @Retention(AnnotationRetention.SOURCE)
    annotation class StartPosition

    interface Listener {
        fun onUpdateCurrentIndex(index: Int, endIndex: Int)
        fun onTapSliderArea()
        fun onTapMenuArea()
        fun onTapErrorText(index: Int)
        fun onLongPressPage(index: Int)
    }

    class Builder(val context: Context, val adapter: Adapter) {
        internal var listener: Listener? = null
        internal var layoutMode = LAYOUT_LEFT_TO_RIGHT
        internal var scaleMode = SCALE_FIT
        internal var startPosition = START_POSITION_TOP_LEFT
        internal var startPage = 0
        internal var backgroundColor = Color.BLACK
        internal var pagerInterval = 48
        internal var scrollInterval = 24
        internal var doublePageEnabled = false
        internal var doublePageOffset = false
        internal var pageMinHeight = 256
        internal var pageInfoInterval = 24
        internal var progressColor = Color.WHITE
        internal var progressSize = 56
        internal var pageTextColor = Color.WHITE
        internal var pageTextSize = 56
        internal var pageTextTypeface: Typeface = Typeface.DEFAULT
        internal var errorTextColor = Color.RED
        internal var errorTextSize = 24
        internal var emptyString = "Empty"

        fun setListener(value: Listener?) = apply { listener = value }
        fun setLayoutMode(@LayoutMode value: Int) = apply { layoutMode = value }
        fun setScaleMode(@ScaleMode value: Int) = apply { scaleMode = value }
        fun setStartPosition(@StartPosition value: Int) = apply { startPosition = value }
        fun setStartPage(value: Int) = apply { startPage = value }
        fun setBackgroundColor(value: Int) = apply { backgroundColor = value }
        fun setPagerInterval(value: Int) = apply { pagerInterval = value }
        fun setScrollInterval(value: Int) = apply { scrollInterval = value }
        fun setDoublePageEnabled(value: Boolean) = apply { doublePageEnabled = value }
        fun setDoublePageOffset(value: Boolean) = apply { doublePageOffset = value }
        fun setPageMinHeight(value: Int) = apply { pageMinHeight = value }
        fun setPageInfoInterval(value: Int) = apply { pageInfoInterval = value }
        fun setProgressColor(value: Int) = apply { progressColor = value }
        fun setProgressSize(value: Int) = apply { progressSize = value }
        fun setPageTextColor(value: Int) = apply { pageTextColor = value }
        fun setPageTextSize(value: Int) = apply { pageTextSize = value }
        fun setPageTextTypeface(value: Typeface) = apply { pageTextTypeface = value }
        fun setErrorTextColor(value: Int) = apply { errorTextColor = value }
        fun setErrorTextSize(value: Int) = apply { errorTextSize = value }
        fun setEmptyString(value: String) = apply { emptyString = value }
        fun build(): GalleryView = GalleryView(this)
    }

    abstract class Adapter {
        protected var galleryView: GalleryView? = null

        internal fun setGalleryView(view: GalleryView) {
            galleryView = view
        }
        fun bind(view: GalleryPageView, index: Int) {
            view.setIndex(index)
            onBind(view, index)
        }
        fun unbind(view: GalleryPageView) {
            onUnbind(view, view.getIndex())
            view.setIndex(GalleryPageView.INVALID_INDEX)
        }
        abstract fun onBind(view: GalleryPageView, index: Int)
        abstract fun onUnbind(view: GalleryPageView, index: Int)
        abstract fun size(): Int
    }

    abstract class LayoutManager(protected val galleryView: GalleryView) {
        abstract fun onAttach(iterator: Adapter)
        abstract fun onDetach(): Adapter
        abstract fun onFill()
        abstract fun onDown()
        abstract fun onUp()
        abstract fun onDoubleTapConfirmed(x: Float, y: Float)
        abstract fun onScroll(dx: Float, dy: Float, totalX: Float, totalY: Float, x: Float, y: Float)
        abstract fun onFling(velocityX: Float, velocityY: Float)
        abstract fun canScale(): Boolean
        abstract fun onScale(focusX: Float, focusY: Float, scale: Float)
        abstract fun onUpdateAnimation(time: Long): Boolean
        abstract fun onDataChanged()
        abstract fun onPageLeft()
        abstract fun onPageRight()
        abstract fun isTapOrPressDisable(): Boolean
        abstract fun findPageByIndex(index: Int): GalleryPageView?
        abstract fun getCurrentIndex(): Int
        abstract fun setCurrentIndex(index: Int)
        abstract fun getIndexUnder(x: Float, y: Float): Int
        abstract fun getInternalCurrentIndex(): Int
        protected fun placeCenter(view: GLView) {
            val spec = MeasureSpec.makeMeasureSpec(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
            view.measure(spec, spec)
            val width = view.measuredWidth
            val height = view.measuredHeight
            val left = galleryView.width / 2 - width / 2
            val top = galleryView.height / 2 - height / 2
            view.layout(left, top, left + width, top + height)
        }
    }

    companion object {
        const val LAYOUT_LEFT_TO_RIGHT = 0
        const val LAYOUT_RIGHT_TO_LEFT = 1
        const val LAYOUT_TOP_TO_BOTTOM = 2
        const val SCALE_ORIGIN = ImageView.SCALE_ORIGIN
        const val SCALE_FIT_WIDTH = ImageView.SCALE_FIT_WIDTH
        const val SCALE_FIT_HEIGHT = ImageView.SCALE_FIT_HEIGHT
        const val SCALE_FIT = ImageView.SCALE_FIT
        const val SCALE_FIXED = ImageView.SCALE_FIXED
        const val START_POSITION_TOP_LEFT = ImageView.START_POSITION_TOP_LEFT
        const val START_POSITION_TOP_RIGHT = ImageView.START_POSITION_TOP_RIGHT
        const val START_POSITION_BOTTOM_LEFT = ImageView.START_POSITION_BOTTOM_LEFT
        const val START_POSITION_BOTTOM_RIGHT = ImageView.START_POSITION_BOTTOM_RIGHT
        const val START_POSITION_CENTER = ImageView.START_POSITION_CENTER

        fun sanitizeLayoutMode(mode: Int): Int = if (mode in LAYOUT_LEFT_TO_RIGHT..LAYOUT_TOP_TO_BOTTOM) mode else LAYOUT_LEFT_TO_RIGHT

        fun sanitizeScaleMode(mode: Int): Int = if (mode in SCALE_ORIGIN..SCALE_FIXED) mode else SCALE_FIT

        fun sanitizeStartPosition(position: Int): Int = if (position in START_POSITION_TOP_LEFT..START_POSITION_CENTER) position else START_POSITION_TOP_LEFT

        fun currentRangeEnd(index: Int, pairSize: Int): Int = if (index == GalleryPageView.INVALID_INDEX) index else index + pairSize - 1

        fun currentRangeChanged(oldStart: Int, oldEnd: Int, start: Int, end: Int): Boolean = oldStart != start || oldEnd != end
    }
}
