/*
 * Copyright (C) 2010 The Android Open Source Project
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

package com.hippo.glview.view

import android.graphics.Color
import android.graphics.Rect
import android.os.Parcelable
import android.os.SystemClock
import android.util.Log
import android.util.SparseArray
import android.view.MotionEvent
import androidx.annotation.IntDef
import com.hippo.glview.anim.CanvasAnimation
import com.hippo.glview.glrenderer.GLCanvas
import com.hippo.glview.glrenderer.GLPaint
import com.hippo.yorozuya.AssertUtils

open class GLView : TouchOwner {
    @JvmField
    protected val mBounds = Rect()

    @JvmField
    protected val mPaddings = Rect()

    @JvmField
    protected var mParent: GLView? = null

    @JvmField
    protected var mMeasuredWidth = 0

    @JvmField
    protected var mMeasuredHeight = 0

    @JvmField
    protected var mScrollY = 0

    @JvmField
    protected var mScrollX = 0

    private val positionInRoot = IntArray(2)
    private val tempRect = Rect()
    private var root: GLRoot? = null
    private var components: ArrayList<GLView>? = null
    private var motionTarget: GLView? = null
    private var animation: CanvasAnimation? = null
    private var viewFlags = 0
    private var lastWidthSpec = -1
    private var lastHeightSpec = -1
    private var id = NO_ID
    private var minHeight = 0
    private var minWidth = 0
    private var layoutParams: LayoutParams? = null
    private var backgroundColor = Color.TRANSPARENT
    private var touchHelper: TouchHelper? = null
    private var hotspotX = 0f
    private var hotspotY = 0f
    private var pressed = false
    private var onClickListener: OnClickListener? = null
    private var onLongClickListener: OnLongClickListener? = null

    open fun startAnimation(animation: CanvasAnimation?, atOnce: Boolean) {
        val root = getGLRoot() ?: throw IllegalStateException()
        this.animation = animation
        if (animation != null) {
            animation.start()
            if (atOnce) animation.setStartTime(AnimationTime.get()) else root.registerLaunchedAnimation(animation)
        }
        invalidate()
    }

    @Visibility
    open fun getVisibility(): Int {
        var visibility = viewFlags and FLAG_INVISIBLE
        if (visibility == VISIBILITY_INVALID) {
            visibility = VISIBLE
            viewFlags = (viewFlags and FLAG_INVISIBLE.inv()) or visibility
        }
        return visibility
    }

    open fun setVisibility(@Visibility visibility: Int) {
        val oldVisibility = getVisibility()
        if (visibility == oldVisibility) return
        viewFlags = (viewFlags and FLAG_INVISIBLE.inv()) or visibility
        onVisibilityChanged(this, visibility)
        if (oldVisibility == GONE || visibility == GONE) requestLayout() else invalidate()
    }

    internal fun attachToRoot(root: GLRoot) {
        AssertUtils.assertTrue(mParent == null && this.root == null)
        onAttachToRoot(root)
    }

    internal fun detachFromRoot() {
        AssertUtils.assertTrue(mParent == null && root != null)
        onDetachFromRoot()
    }

    internal fun pause() = onPause()

    internal fun resume() = onResume()

    open fun isAttachedToRoot(): Boolean = root != null

    open fun getComponentCount(): Int = components?.size ?: 0

    open fun getComponent(index: Int): GLView = (components ?: throw ArrayIndexOutOfBoundsException(index))[index]

    open fun addComponent(component: GLView?) = addComponent(component, -1, null)

    open fun addComponent(component: GLView?, index: Int) = addComponent(component, index, null)

    open fun addComponent(component: GLView?, params: LayoutParams?) = addComponent(component, -1, params)

    open fun addComponent(component: GLView?, index: Int, params: LayoutParams?) {
        requireNotNull(component) { "Cannot add a null child view to a ViewGroup" }
        check(component.mParent == null) { "Component $this being added, but it already has a parent" }
        val insertIndex = if (index < 0) getComponentCount() else index
        val actualParams = if (params == null) {
            generateDefaultLayoutParams()
        } else if (!checkLayoutParams(params)) {
            generateLayoutParams(params)
        } else {
            params
        }
        val children = components ?: ArrayList<GLView>().also { components = it }
        children.add(insertIndex, component)
        component.mParent = this
        component.setLayoutParams(actualParams)
        root?.let { component.onAttachToRoot(it) }
    }

    open fun removeComponent(component: GLView?) {
        if (components?.remove(component) == true) removeOneComponent(component!!)
    }

    open fun removeComponentAt(index: Int): Boolean {
        val children = components ?: return false
        if (index < 0 || index >= getComponentCount()) return false
        removeOneComponent(children.removeAt(index))
        return true
    }

    open fun removeAllComponents() {
        val children = components!!
        for (i in 0 until children.size) removeOneComponent(children[i])
        children.clear()
    }

    private fun removeOneComponent(component: GLView) {
        if (motionTarget === component) {
            val now = SystemClock.uptimeMillis()
            val cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
            dispatchTouchEvent(cancel)
            cancel.recycle()
        }
        component.onDetachFromRoot()
        component.mParent = null
    }

    open fun getId(): Int = id

    open fun setId(id: Int) {
        this.id = id
    }

    open fun bounds(): Rect = mBounds

    override fun setHotspot(x: Float, y: Float) {
        hotspotX = x
        hotspotY = y
    }

    open fun getHotspotX(): Float = hotspotX

    open fun getHotspotY(): Float = hotspotY

    override fun isEnabled(): Boolean = true

    override fun isPressed(): Boolean = pressed

    override fun setPressed(pressed: Boolean) {
        this.pressed = pressed
    }

    override fun isClickable(): Boolean = onClickListener != null

    override fun isLongClickable(): Boolean = onLongClickListener != null

    override fun performClick() {
        onClickListener?.onClick(this)
    }

    override fun performLongClick(): Boolean = onLongClickListener?.onLongClick(this) ?: false

    open fun setOnClickListener(listener: OnClickListener?) {
        onClickListener = listener
    }

    open fun setOnLongClickListener(listener: OnLongClickListener?) {
        onLongClickListener = listener
    }

    override fun getWidth(): Int = mBounds.right - mBounds.left

    override fun getHeight(): Int = mBounds.bottom - mBounds.top

    open fun offsetTopAndBottom(offset: Int) {
        if (offset != 0) {
            mBounds.offset(0, offset)
            dispatchNotifyPositionInRoot()
            invalidate()
        }
    }

    open fun offsetLeftAndRight(offset: Int) {
        if (offset != 0) {
            mBounds.offset(offset, 0)
            dispatchNotifyPositionInRoot()
            invalidate()
        }
    }

    open fun getGLRoot(): GLRoot? = root

    open fun invalidate() {
        getGLRoot()?.requestRender()
    }

    open fun requestLayout() {
        viewFlags = viewFlags or FLAG_LAYOUT_REQUESTED
        lastWidthSpec = -1
        lastHeightSpec = -1
        val parent = mParent
        if (parent != null) parent.requestLayout() else getGLRoot()?.requestLayoutContentPane()
    }

    open fun render(canvas: GLCanvas) {
        if (Color.alpha(backgroundColor) != 0) {
            canvas.fillRect(0f, 0f, getWidth().toFloat(), getHeight().toFloat(), backgroundColor)
        }
        onRender(canvas)
        canvas.save()
        for (i in 0 until getComponentCount()) renderChild(canvas, getComponent(i))
        canvas.restore()
        if (DEBUG_DRAW_BOUNDS) {
            canvas.drawRect(0f, 0f, getWidth().toFloat(), getHeight().toFloat(), mDrawBoundsPaint)
        }
    }

    open fun onRender(canvas: GLCanvas) {}

    open fun setBackgroundColor(color: Int) {
        backgroundColor = color
    }

    protected open fun renderChild(canvas: GLCanvas, component: GLView) {
        if (component.getVisibility() != VISIBLE) return
        getValidRect(tempRect)
        if (tempRect.isEmpty) return
        val xOffset = component.mBounds.left - mScrollX
        val yOffset = component.mBounds.top - mScrollY
        canvas.translate(xOffset.toFloat(), yOffset.toFloat())
        val anim = component.animation
        if (anim != null) {
            canvas.save(anim.getCanvasSaveFlags())
            if (anim.calculate(AnimationTime.get())) invalidate() else component.animation = null
            anim.apply(canvas)
        }
        component.render(canvas)
        if (anim != null) canvas.restore()
        canvas.translate((-xOffset).toFloat(), (-yOffset).toFloat())
    }

    protected open fun onTouch(event: MotionEvent): Boolean {
        val helper = touchHelper ?: TouchHelper(this).also { touchHelper = it }
        return helper.onTouch(event)
    }

    protected open fun dispatchTouchEvent(
        event: MotionEvent,
        x: Int,
        y: Int,
        component: GLView,
        checkBounds: Boolean,
    ): Boolean {
        val rect = component.mBounds
        val left = rect.left
        val top = rect.top
        if (!checkBounds || rect.contains(x, y)) {
            event.offsetLocation((-left).toFloat(), (-top).toFloat())
            if (component.dispatchTouchEvent(event)) {
                event.offsetLocation(left.toFloat(), top.toFloat())
                return true
            }
            event.offsetLocation(left.toFloat(), top.toFloat())
        }
        return false
    }

    protected open fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val x = event.x.toInt()
        val y = event.y.toInt()
        val action = event.action
        val target = motionTarget
        if (target != null) {
            if (action == MotionEvent.ACTION_DOWN) {
                val cancel = MotionEvent.obtain(event)
                cancel.action = MotionEvent.ACTION_CANCEL
                dispatchTouchEvent(cancel, x, y, target, false)
                motionTarget = null
            } else {
                dispatchTouchEvent(event, x, y, target, false)
                if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_UP) motionTarget = null
                return true
            }
        }
        if (action == MotionEvent.ACTION_DOWN) {
            for (i in getComponentCount() - 1 downTo 0) {
                val component = getComponent(i)
                if (component.getVisibility() != VISIBLE) continue
                if (dispatchTouchEvent(event, x, y, component, true)) {
                    motionTarget = component
                    return true
                }
            }
        }
        return onTouch(event)
    }

    internal fun dispatchRootTouchEvent(event: MotionEvent): Boolean = dispatchTouchEvent(event)

    open fun saveHierarchyState(container: SparseArray<Parcelable>) = dispatchSaveInstanceState(container)

    protected open fun dispatchSaveInstanceState(container: SparseArray<Parcelable>) {
        if (id != NO_ID) onSaveInstanceState()?.let { container.put(id, it) }
        for (i in 0 until getComponentCount()) getComponent(i).dispatchSaveInstanceState(container)
    }

    protected open fun onSaveInstanceState(): Parcelable? = null

    open fun restoreHierarchyState(container: SparseArray<Parcelable>) = dispatchRestoreInstanceState(container)

    protected open fun dispatchRestoreInstanceState(container: SparseArray<Parcelable>) {
        if (id != NO_ID) container.get(id)?.let { onRestoreInstanceState(it) }
        for (i in 0 until getComponentCount()) getComponent(i).dispatchRestoreInstanceState(container)
    }

    protected open fun onRestoreInstanceState(state: Parcelable?) {
        require(state == null) { "Please override onRestoreInstanceState" }
    }

    open fun setPaddings(left: Int, top: Int, right: Int, bottom: Int) = mPaddings.set(left, top, right, bottom)

    open fun setPaddingLeft(left: Int) {
        mPaddings.left = left
    }

    open fun setPaddingTop(top: Int) {
        mPaddings.top = top
    }

    open fun setPaddingRight(right: Int) {
        mPaddings.right = right
    }

    open fun setPaddingBottom(bottom: Int) {
        mPaddings.bottom = bottom
    }

    open fun getPaddings(): Rect = mPaddings

    open fun layout(left: Int, top: Int, right: Int, bottom: Int) {
        val sizeChanged = setBounds(left, top, right, bottom)
        val forceLayout = viewFlags and FLAG_LAYOUT_REQUESTED == FLAG_LAYOUT_REQUESTED
        if (sizeChanged || forceLayout) {
            notifyPositionInRoot()
            onLayout(sizeChanged, left, top, right, bottom)
        } else {
            dispatchNotifyPositionInRoot()
        }
        viewFlags = viewFlags and FLAG_LAYOUT_REQUESTED.inv()
    }

    open fun dispatchNotifyPositionInRoot() {
        if (notifyPositionInRoot()) {
            for (i in 0 until getComponentCount()) getComponent(i).dispatchNotifyPositionInRoot()
        }
    }

    open fun notifyPositionInRoot(): Boolean {
        val oldX = positionInRoot[0]
        val oldY = positionInRoot[1]
        val parent = mParent
        if (parent == null) {
            positionInRoot[0] = 0
            positionInRoot[1] = 0
        } else {
            parent.getPositionInRoot(positionInRoot)
            positionInRoot[0] += mBounds.left
            positionInRoot[1] += mBounds.top
        }
        val x = positionInRoot[0]
        val y = positionInRoot[1]
        if (x != oldX || y != oldY) {
            onPositionInRootChanged(x, y, oldX, oldY)
            return true
        }
        return false
    }

    private fun setBounds(left: Int, top: Int, right: Int, bottom: Int): Boolean {
        val oldWidth = mBounds.right - mBounds.left
        val oldHeight = mBounds.bottom - mBounds.top
        val newWidth = right - left
        val newHeight = bottom - top
        val changed = oldWidth != newWidth || oldHeight != newHeight
        mBounds.set(left, top, right, bottom)
        if (changed) onSizeChanged(newWidth, newHeight, oldWidth, oldHeight)
        return changed
    }

    protected open fun onSizeChanged(newW: Int, newH: Int, oldW: Int, oldH: Int) {}

    protected open fun onPositionInRootChanged(x: Int, y: Int, oldX: Int, oldY: Int) {}

    open fun getPositionInRoot(position: IntArray) {
        AssertUtils.assertEquals("position should be 2 length int array", position.size, 2)
        position[0] = positionInRoot[0]
        position[1] = positionInRoot[1]
    }

    open fun getValidRect(rect: Rect) {
        val root = root
        if (root == null) {
            rect.setEmpty()
            return
        }
        val x = positionInRoot[0]
        val y = positionInRoot[1]
        rect.set(x, y, x + getWidth(), y + getHeight())
        if (!rect.intersect(0, 0, root.getWidth(), root.getHeight())) {
            rect.setEmpty()
            return
        }
        rect.offset(-x, -y)
    }

    open fun measure(widthSpec: Int, heightSpec: Int) {
        val forceLayout = viewFlags and FLAG_LAYOUT_REQUESTED == FLAG_LAYOUT_REQUESTED
        val isExactly = MeasureSpec.getMode(widthSpec) == MeasureSpec.EXACTLY &&
            MeasureSpec.getMode(heightSpec) == MeasureSpec.EXACTLY
        val matchingSize = isExactly &&
            getMeasuredWidth() == MeasureSpec.getSize(widthSpec) &&
            getMeasuredHeight() == MeasureSpec.getSize(heightSpec)
        if (forceLayout || !matchingSize && (widthSpec != lastWidthSpec || heightSpec != lastHeightSpec)) {
            lastWidthSpec = widthSpec
            lastHeightSpec = heightSpec
            viewFlags = viewFlags and FLAG_SET_MEASURED_SIZE.inv()
            onMeasure(widthSpec, heightSpec)
            check(viewFlags and FLAG_SET_MEASURED_SIZE != 0) {
                "${javaClass.name} should call setMeasuredSize() in onMeasure()"
            }
        }
    }

    protected open fun onMeasure(widthSpec: Int, heightSpec: Int) {
        setMeasuredSize(
            getDefaultSize(getSuggestedMinimumWidth(), widthSpec),
            getDefaultSize(getSuggestedMinimumHeight(), heightSpec),
        )
    }

    protected open fun getSuggestedMinimumHeight(): Int = getMinimumHeight() + mPaddings.top + mPaddings.bottom

    protected open fun getSuggestedMinimumWidth(): Int = getMinimumWidth() + mPaddings.left + mPaddings.right

    open fun getMinimumHeight(): Int = minHeight

    open fun setMinimumHeight(height: Int) {
        minHeight = height
        requestLayout()
    }

    open fun getMinimumWidth(): Int = minWidth

    open fun setMinimumWidth(width: Int) {
        minWidth = width
        requestLayout()
    }

    protected open fun setMeasuredSize(width: Int, height: Int) {
        viewFlags = viewFlags or FLAG_SET_MEASURED_SIZE
        mMeasuredWidth = width
        mMeasuredHeight = height
    }

    open fun getMeasuredWidth(): Int = mMeasuredWidth

    open fun getMeasuredHeight(): Int = mMeasuredHeight

    protected open fun onLayout(changeSize: Boolean, left: Int, top: Int, right: Int, bottom: Int) {}

    open fun getLayoutParams(): LayoutParams? = layoutParams

    open fun setLayoutParams(params: LayoutParams?) {
        val actualParams = params ?: mParent?.generateDefaultLayoutParams()
            ?: throw NullPointerException("Layout parameters cannot be null")
        layoutParams = actualParams
        requestLayout()
    }

    protected open fun checkLayoutParams(p: LayoutParams?): Boolean = p != null

    protected open fun generateDefaultLayoutParams(): LayoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)

    protected open fun generateLayoutParams(p: LayoutParams?): LayoutParams = LayoutParams(p!!)

    open fun getBoundsOf(descendant: GLView?, out: Rect): Boolean {
        if (descendant == null) return false
        var xOffset = 0
        var yOffset = 0
        var view: GLView? = descendant
        while (view !== this) {
            if (view == null) return false
            xOffset += view.mBounds.left
            yOffset += view.mBounds.top
            view = view.mParent
        }
        out.set(xOffset, yOffset, xOffset + descendant.getWidth(), yOffset + descendant.getHeight())
        return true
    }

    protected open fun onVisibilityChanged(changedView: GLView, @Visibility visibility: Int) {
        for (i in 0 until getComponentCount()) getComponent(i).onVisibilityChanged(changedView, visibility)
    }

    open fun onAttachToRoot(root: GLRoot?) {
        this.root = root
        for (i in 0 until getComponentCount()) getComponent(i).onAttachToRoot(root)
    }

    open fun onDetachFromRoot() {
        for (i in 0 until getComponentCount()) getComponent(i).onDetachFromRoot()
        root = null
    }

    open fun onPause() {
        for (i in 0 until getComponentCount()) getComponent(i).onPause()
    }

    open fun onResume() {
        for (i in 0 until getComponentCount()) getComponent(i).onResume()
    }

    open fun lockRendering() {
        root?.lockRenderThread()
    }

    open fun unlockRendering() {
        root?.unlockRenderThread()
    }

    internal fun dumpTree(prefix: String) {
        Log.d(TAG, prefix + javaClass.simpleName)
        for (i in 0 until getComponentCount()) getComponent(i).dumpTree("$prefix....")
    }

    @IntDef(VISIBLE, INVISIBLE, GONE)
    @Retention(AnnotationRetention.SOURCE)
    annotation class Visibility

    fun interface OnClickListener {
        fun onClick(view: GLView): Boolean
    }

    fun interface OnLongClickListener {
        fun onLongClick(view: GLView): Boolean
    }

    open class MeasureSpec {
        companion object {
            private const val MODE_SHIFT = 30
            const val UNSPECIFIED = 0
            const val EXACTLY = 1 shl MODE_SHIFT
            const val AT_MOST = 2 shl MODE_SHIFT
            private const val MODE_MASK = 0x3 shl MODE_SHIFT

            @JvmStatic
            fun makeMeasureSpec(size: Int, mode: Int): Int = (size and MODE_MASK.inv()) or (mode and MODE_MASK)

            @JvmStatic
            fun getMode(measureSpec: Int): Int = measureSpec and MODE_MASK

            @JvmStatic
            fun getSize(measureSpec: Int): Int = measureSpec and MODE_MASK.inv()

            @JvmStatic
            fun toString(measureSpec: Int): String {
                val mode = getMode(measureSpec)
                val modeText = when (mode) {
                    UNSPECIFIED -> "UNSPECIFIED"
                    EXACTLY -> "EXACTLY"
                    AT_MOST -> "AT_MOST"
                    else -> mode.toString()
                }
                return "MeasureSpec: $modeText ${getSize(measureSpec)}"
            }
        }
    }

    open class LayoutParams {
        @JvmField
        var width: Int

        @JvmField
        var height: Int

        constructor(width: Int, height: Int) {
            this.width = width
            this.height = height
        }

        constructor(source: LayoutParams) {
            width = source.width
            height = source.height
        }

        companion object {
            const val MATCH_PARENT = -1
            const val WRAP_CONTENT = -2
        }
    }

    open class GravityLayoutParams : LayoutParams {
        @JvmField
        var gravity = Gravity.NO_GRAVITY

        constructor(source: LayoutParams) : super(source) {
            if (source is GravityLayoutParams) gravity = source.gravity
        }

        constructor(width: Int, height: Int) : super(width, height)
    }

    companion object {
        const val VISIBLE = 0
        const val INVISIBLE = 1
        const val GONE = 2
        const val VISIBILITY_INVALID = 3
        const val NO_ID = -1
        private const val TAG = "GLView"
        private const val DEBUG_DRAW_BOUNDS = false
        private const val FLAG_INVISIBLE = 3
        private const val FLAG_SET_MEASURED_SIZE = 4
        private const val FLAG_LAYOUT_REQUESTED = 8

        @JvmField
        protected val mDrawBoundsPaint = GLPaint().apply {
            setColor(Color.RED)
            setLineWidth(2f)
        }

        @JvmStatic
        fun getDefaultBegin(size: Int, specSize: Int, paddingBegin: Int, paddingFinish: Int, @Gravity.PositionMode position: Int): Int = when (position) {
            Gravity.POSITION_FINISH -> size - paddingFinish - specSize
            Gravity.POSITION_CENTER -> (size - paddingBegin - paddingFinish) / 2 - specSize / 2 + paddingBegin
            else -> paddingBegin
        }

        @JvmStatic
        fun getDefaultSize(size: Int, measureSpec: Int): Int {
            val specSize = MeasureSpec.getSize(measureSpec)
            return when (MeasureSpec.getMode(measureSpec)) {
                MeasureSpec.EXACTLY -> specSize
                MeasureSpec.AT_MOST -> if (size == 0) specSize else minOf(size, specSize)
                else -> size
            }
        }

        @JvmStatic
        fun getMaxSize(size: Int, measureSpec: Int): Int = when (MeasureSpec.getMode(measureSpec)) {
            MeasureSpec.EXACTLY, MeasureSpec.AT_MOST -> MeasureSpec.getSize(measureSpec)
            else -> size
        }

        @JvmStatic
        fun getComponentSpec(spec: Int, childSize: Int): Int {
            val specMode = MeasureSpec.getMode(spec)
            val size = maxOf(0, MeasureSpec.getSize(spec))
            var resultSize = 0
            var resultMode = 0
            when (specMode) {
                MeasureSpec.EXACTLY -> when {
                    childSize >= 0 -> {
                        resultSize = childSize
                        resultMode = MeasureSpec.EXACTLY
                    }
                    childSize == LayoutParams.MATCH_PARENT -> {
                        resultSize = size
                        resultMode = MeasureSpec.EXACTLY
                    }
                    childSize == LayoutParams.WRAP_CONTENT -> {
                        resultSize = size
                        resultMode = MeasureSpec.AT_MOST
                    }
                }
                MeasureSpec.AT_MOST -> when {
                    childSize >= 0 -> {
                        resultSize = childSize
                        resultMode = MeasureSpec.EXACTLY
                    }
                    childSize == LayoutParams.MATCH_PARENT || childSize == LayoutParams.WRAP_CONTENT -> {
                        resultSize = size
                        resultMode = MeasureSpec.AT_MOST
                    }
                }
                MeasureSpec.UNSPECIFIED -> if (childSize >= 0) {
                    resultSize = childSize
                    resultMode = MeasureSpec.EXACTLY
                }
            }
            return MeasureSpec.makeMeasureSpec(resultSize, resultMode)
        }

        @JvmStatic
        fun measureComponent(component: GLView, widthSpec: Int, heightSpec: Int) {
            val lp = component.getLayoutParams()!!
            component.measure(getComponentSpec(widthSpec, lp.width), getComponentSpec(heightSpec, lp.height))
        }

        @JvmStatic
        fun measureAllComponents(parent: GLView, widthSpec: Int, heightSpec: Int) {
            for (i in 0 until parent.getComponentCount()) {
                val component = parent.getComponent(i)
                if (component.getVisibility() != GONE) measureComponent(component, widthSpec, heightSpec)
            }
        }
    }
}
