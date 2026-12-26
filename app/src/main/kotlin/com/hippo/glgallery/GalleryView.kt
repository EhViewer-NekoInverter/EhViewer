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

class GalleryView(
    private val context: Context,
    adapter: Adapter,
    private val listener: Listener? = null,
    layoutMode: LayoutMode = LayoutMode.LEFT_TO_RIGHT,
    private var scaleMode: ScaleMode = ScaleMode.FIT,
    private var startPosition: StartPosition = StartPosition.TOP_LEFT,
    startPage: Int = 0,
    backgroundColor: Int = Color.BLACK,
    private var pagerInterval: Int = 48,
    private var scrollInterval: Int = 24,
    private var doublePageEnabled: Boolean = false,
    private var doublePageOffset: Boolean = false,
    private val pageMinHeight: Int = 256,
    private val pageInfoInterval: Int = 24,
    private val progressColor: Int = Color.WHITE,
    private val progressSize: Int = 56,
    private val pageTextColor: Int = Color.WHITE,
    private val pageTextSize: Int = 56,
    private val pageTextTypeface: Typeface = Typeface.DEFAULT,
    private val errorTextColor: Int = Color.RED,
    private val errorTextSize: Int = 24,
    val emptyString: String = "Empty",
) : GLView(), GestureRecognizer.Listener {
    private var adapter: Adapter? = adapter.also { it.setGalleryView(this) }
    private val gestureRecognizer = GestureRecognizer(context, this)
    private val pagePool = Pool<GalleryPageView>(5)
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
    private var enableRequestFill = true
    private var requestFill = false
    private var willFill = false
    private var pageStructureChanged = false
    private var scaling = false
    private var scrolling = false
    private var firstScroll = false
    private var currentLayoutMode = layoutMode
    private var index = startPage.coerceAtLeast(0)

    var layoutMode: LayoutMode
        get() = currentLayoutMode
        set(value) {
            postMethod { setLayoutModeInternal(value) }
        }

    init {
        this.backgroundColor = backgroundColor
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
            LayoutMode.LEFT_TO_RIGHT, LayoutMode.RIGHT_TO_LEFT -> {
                val manager = ensurePagerLayoutManager()
                manager.setMode(currentLayoutMode)
                manager.onAttach(requireNotNull(adapter))
                manager.goTo(index)
                adapter = null
                layoutManager = manager
            }
            LayoutMode.TOP_TO_BOTTOM -> {
                val manager = ensureScrollLayoutManager()
                manager.onAttach(requireNotNull(adapter))
                manager.goTo(index)
                adapter = null
                layoutManager = manager
            }
        }
        requestFill()
    }

    private fun detachLayoutManager() {
        val manager = layoutManager ?: return
        index = manager.internalIndex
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
        if (manager != null) manager.goTo(page) else index = page
    }

    fun pageLeft() = postMethod { layoutManager?.onPageLeft() }
    fun pageRight() = postMethod { layoutManager?.onPageRight() }
    fun setScaleMode(mode: ScaleMode) = postMethod {
        scaleMode = mode
        pagerLayoutManager?.setScaleMode(mode)
    }
    fun setStartPosition(position: StartPosition) = postMethod {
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
        if (layoutManager?.isTapOrPressDisabled == true) return
        postMethod {
            if (!scaling) {
                val pageIndex = layoutManager?.indexAt(x, y) ?: GalleryPageView.INVALID_INDEX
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
        if (!scrolling && layoutManager?.canScale == true) scaling = true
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
                view.isError && view.isUnderInfo(x - view.bounds.left, y - view.bounds.top)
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
        if (manager.isTapOrPressDisabled) return
        val page = findPageUnder(x, y)
        if (page != null && page.index != GalleryPageView.INVALID_INDEX &&
            page.isError && page.isUnderInfo(x - page.bounds.left, y - page.bounds.top)
        ) {
            listener?.onTapErrorText(page.index)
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
        if (scrolling || layoutManager?.canScale == false) return
        scaling = true
        layoutManager?.onScale(focusX, focusY, scale)
    }

    private fun setLayoutModeInternal(mode: LayoutMode) {
        if (currentLayoutMode == mode) return
        currentLayoutMode = mode
        val manager = layoutManager ?: return
        when (mode) {
            LayoutMode.LEFT_TO_RIGHT, LayoutMode.RIGHT_TO_LEFT -> {
                val pager = ensurePagerLayoutManager()
                pager.setMode(mode)
                if (manager !== pager) {
                    val current = manager.internalIndex
                    pager.onAttach(manager.onDetach())
                    pager.goTo(current)
                    layoutManager = pager
                }
            }
            LayoutMode.TOP_TO_BOTTOM -> {
                val scroll = ensureScrollLayoutManager()
                val current = manager.internalIndex
                scroll.onAttach(manager.onDetach())
                scroll.goTo(current)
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
        val newIndex = layoutManager?.currentIndex ?: GalleryPageView.INVALID_INDEX
        currentIndex.lazySet(newIndex)
        val pager = pagerLayoutManager.takeIf { newIndex >= 0 && layoutManager === it }
        val pairSize = pager?.getPairSize(newIndex) ?: 1
        currentEndIndex = if (newIndex == GalleryPageView.INVALID_INDEX) newIndex else newIndex + pairSize - 1
        if (oldIndex != newIndex || oldEnd != currentEndIndex) listener?.onUpdateCurrentIndex(newIndex, currentEndIndex)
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

    interface Listener {
        fun onUpdateCurrentIndex(index: Int, endIndex: Int)
        fun onTapSliderArea()
        fun onTapMenuArea()
        fun onTapErrorText(index: Int)
        fun onLongPressPage(index: Int)
    }

    abstract class Adapter {
        protected var galleryView: GalleryView? = null

        internal fun setGalleryView(view: GalleryView) {
            galleryView = view
        }

        fun bind(view: GalleryPageView, index: Int) {
            view.index = index
            onBind(view, index)
        }
        fun unbind(view: GalleryPageView) {
            onUnbind(view, view.index)
            view.index = GalleryPageView.INVALID_INDEX
        }
        abstract fun onBind(view: GalleryPageView, index: Int)
        abstract fun onUnbind(view: GalleryPageView, index: Int)
        abstract val size: Int
    }

    abstract class LayoutManager(protected val galleryView: GalleryView) {
        private var attachedAdapter: Adapter? = null
        private var errorView: GLTextureView? = null
        private var errorText: String? = null

        protected val adapterOrNull get() = attachedAdapter
        protected val adapter: Adapter get() = checkNotNull(attachedAdapter) { "${javaClass.simpleName} is not attached" }
        protected val isAttached get() = attachedAdapter != null

        fun onAttach(adapter: Adapter) {
            check(attachedAdapter == null) { "${javaClass.simpleName} is attached" }
            attachedAdapter = adapter
            onAttached()
        }

        fun onDetach(): Adapter {
            val result = adapter
            onDetaching()
            attachedAdapter = null
            return result
        }

        protected abstract fun onAttached()

        /** Called while the adapter is still attached, to give back every page. */
        protected abstract fun onDetaching()

        protected fun removeErrorView() {
            errorView?.let {
                galleryView.removeComponent(it)
                galleryView.releaseErrorView(it)
                errorView = null
                errorText = null
            }
        }

        /** Shows the "empty" message in the middle of the gallery. */
        protected fun showEmptyError() {
            val error = galleryView.emptyString
            val view = errorView ?: galleryView.obtainErrorView().also {
                errorView = it
                galleryView.addComponent(it)
            }
            if (error != errorText) {
                errorText = error
                galleryView.bindErrorView(view, error)
            }
            placeCenter(view)
        }
        abstract fun onFill()
        abstract fun onDown()
        abstract fun onUp()
        abstract fun onDoubleTapConfirmed(x: Float, y: Float)
        abstract fun onScroll(dx: Float, dy: Float, totalX: Float, totalY: Float, x: Float, y: Float)
        abstract fun onFling(velocityX: Float, velocityY: Float)
        abstract val canScale: Boolean
        abstract fun onScale(focusX: Float, focusY: Float, scale: Float)
        abstract fun onUpdateAnimation(time: Long): Boolean
        abstract fun onDataChanged()
        abstract fun onPageLeft()
        abstract fun onPageRight()
        abstract val isTapOrPressDisabled: Boolean
        abstract fun findPageByIndex(index: Int): GalleryPageView?
        abstract val currentIndex: Int
        abstract fun goTo(index: Int)
        abstract fun indexAt(x: Float, y: Float): Int
        abstract val internalIndex: Int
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
}
