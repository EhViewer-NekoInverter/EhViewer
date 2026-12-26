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
import android.os.SystemClock
import android.view.MotionEvent
import com.hippo.glview.anim.CanvasAnimation
import com.hippo.glview.glrenderer.GLCanvas

open class GLView : TouchOwner {
    val bounds = Rect()
    val paddings = Rect()

    protected var parentView: GLView? = null

    private val components = ArrayList<GLView>()
    private val positionInRoot = IntArray(2)
    private val tempRect = Rect()
    private var root: GLRootView? = null
    private var motionTarget: GLView? = null
    private var animation: CanvasAnimation? = null
    private var layoutRequested = false
    private var measuredSizeSet = false
    private var lastWidthSpec = -1
    private var lastHeightSpec = -1
    private var touchHelper: TouchHelper? = null

    val componentCount get() = components.size

    var onClickListener: OnClickListener? = null
    var onLongClickListener: OnLongClickListener? = null

    override val width get() = bounds.width()
    override val height get() = bounds.height()
    override val isEnabled get() = true
    override val isClickable get() = onClickListener != null
    override val isLongClickable get() = onLongClickListener != null
    override var isPressed = false

    var visibility = VISIBLE
        set(value) {
            if (field == value) return
            val oldVisibility = field
            field = value
            onVisibilityChanged(this, value)
            if (oldVisibility == GONE || value == GONE) requestLayout() else invalidate()
        }

    open var backgroundColor = Color.TRANSPARENT
        set(value) {
            field = value
            invalidate()
        }

    var minimumWidth = 0
        set(value) {
            field = value
            requestLayout()
        }

    var minimumHeight = 0
        set(value) {
            field = value
            requestLayout()
        }

    var measuredWidth = 0
        private set

    var measuredHeight = 0
        private set

    var layoutParams: LayoutParams? = null
        set(value) {
            field = value ?: parentView?.generateDefaultLayoutParams() ?: throw NullPointerException("Layout parameters cannot be null")
            requestLayout()
        }

    protected open val suggestedMinimumWidth get() = minimumWidth + paddings.left + paddings.right

    protected open val suggestedMinimumHeight get() = minimumHeight + paddings.top + paddings.bottom

    override fun performClick() {
        onClickListener?.onClick(this)
    }

    override fun performLongClick(): Boolean = onLongClickListener?.onLongClick(this) ?: false

    fun startAnimation(animation: CanvasAnimation?, atOnce: Boolean) {
        val root = checkNotNull(root)
        this.animation = animation
        if (animation != null) {
            animation.start()
            if (atOnce) animation.setStartTime(AnimationTime.now) else root.registerLaunchedAnimation(animation)
        }
        invalidate()
    }

    internal fun attachToRoot(root: GLRootView) {
        check(parentView == null && this.root == null)
        onAttachToRoot(root)
    }

    internal fun detachFromRoot() {
        check(parentView == null && root != null)
        onDetachFromRoot()
    }

    fun getComponent(index: Int): GLView = components[index]

    fun addComponent(component: GLView, index: Int = -1, params: LayoutParams? = null) {
        check(component.parentView == null) { "Component $this being added, but it already has a parent" }
        val actualParams = when {
            params == null -> generateDefaultLayoutParams()
            !checkLayoutParams(params) -> generateLayoutParams(params)
            else -> params
        }
        components.add(if (index < 0) components.size else index, component)
        component.parentView = this
        component.layoutParams = actualParams
        root?.let { component.onAttachToRoot(it) }
    }

    fun addComponent(component: GLView, params: LayoutParams?) = addComponent(component, -1, params)

    fun removeComponent(component: GLView) {
        if (!components.remove(component)) return
        if (motionTarget === component) {
            val now = SystemClock.uptimeMillis()
            val cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
            dispatchTouchEvent(cancel)
            cancel.recycle()
        }
        component.onDetachFromRoot()
        component.parentView = null
    }

    fun offsetTopAndBottom(offset: Int) {
        if (offset == 0) return
        bounds.offset(0, offset)
        dispatchNotifyPositionInRoot()
        invalidate()
    }

    open fun invalidate() {
        root?.requestRender()
    }

    open fun requestLayout() {
        layoutRequested = true
        lastWidthSpec = -1
        lastHeightSpec = -1
        val parent = parentView
        if (parent != null) parent.requestLayout() else root?.requestLayoutContentPane()
    }

    open fun render(canvas: GLCanvas) {
        if (Color.alpha(backgroundColor) != 0) {
            canvas.fillRect(0f, 0f, width.toFloat(), height.toFloat(), backgroundColor)
        }
        onRender(canvas)
        getValidRect(tempRect)
        if (tempRect.isEmpty) return
        canvas.save()
        for (component in components) renderChild(canvas, component)
        canvas.restore()
    }

    protected open fun onRender(canvas: GLCanvas) {}

    private fun renderChild(canvas: GLCanvas, component: GLView) {
        if (component.visibility != VISIBLE) return
        val xOffset = component.bounds.left.toFloat()
        val yOffset = component.bounds.top.toFloat()
        canvas.translate(xOffset, yOffset)
        val anim = component.animation
        if (anim != null) {
            canvas.save(anim.canvasSaveFlags)
            if (anim.calculate(AnimationTime.now)) invalidate() else component.animation = null
            anim.apply(canvas)
        }
        component.render(canvas)
        if (anim != null) canvas.restore()
        canvas.translate(-xOffset, -yOffset)
    }

    protected open fun onTouch(event: MotionEvent): Boolean {
        val helper = touchHelper ?: TouchHelper(this).also { touchHelper = it }
        return helper.onTouch(event)
    }

    private fun dispatchTouchEvent(event: MotionEvent, x: Int, y: Int, component: GLView, checkBounds: Boolean): Boolean {
        val rect = component.bounds
        if (checkBounds && !rect.contains(x, y)) return false
        event.offsetLocation(-rect.left.toFloat(), -rect.top.toFloat())
        val handled = component.dispatchTouchEvent(event)
        event.offsetLocation(rect.left.toFloat(), rect.top.toFloat())
        return handled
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
            for (component in components.asReversed()) {
                if (component.visibility != VISIBLE) continue
                if (dispatchTouchEvent(event, x, y, component, true)) {
                    motionTarget = component
                    return true
                }
            }
        }
        return onTouch(event)
    }

    internal fun dispatchRootTouchEvent(event: MotionEvent): Boolean = dispatchTouchEvent(event)

    open fun layout(left: Int, top: Int, right: Int, bottom: Int) {
        val sizeChanged = setBounds(left, top, right, bottom)
        if (sizeChanged || layoutRequested) {
            notifyPositionInRoot()
            onLayout(sizeChanged, left, top, right, bottom)
        } else {
            dispatchNotifyPositionInRoot()
        }
        layoutRequested = false
    }

    private fun dispatchNotifyPositionInRoot() {
        if (notifyPositionInRoot()) {
            for (component in components) component.dispatchNotifyPositionInRoot()
        }
    }

    private fun notifyPositionInRoot(): Boolean {
        val oldX = positionInRoot[0]
        val oldY = positionInRoot[1]
        val parent = parentView
        if (parent == null) {
            positionInRoot[0] = 0
            positionInRoot[1] = 0
        } else {
            positionInRoot[0] = parent.positionInRoot[0] + bounds.left
            positionInRoot[1] = parent.positionInRoot[1] + bounds.top
        }
        val x = positionInRoot[0]
        val y = positionInRoot[1]
        if (x == oldX && y == oldY) return false
        onPositionInRootChanged(x, y, oldX, oldY)
        return true
    }

    private fun setBounds(left: Int, top: Int, right: Int, bottom: Int): Boolean {
        val oldWidth = width
        val oldHeight = height
        bounds.set(left, top, right, bottom)
        val changed = oldWidth != width || oldHeight != height
        if (changed) onSizeChanged(width, height, oldWidth, oldHeight)
        return changed
    }

    protected open fun onSizeChanged(newW: Int, newH: Int, oldW: Int, oldH: Int) {}

    protected open fun onPositionInRootChanged(x: Int, y: Int, oldX: Int, oldY: Int) {}

    /** Gets the part of this view that is visible in the root, in local coordinates. */
    fun getValidRect(rect: Rect) {
        val root = root
        if (root == null) {
            rect.setEmpty()
            return
        }
        val x = positionInRoot[0]
        val y = positionInRoot[1]
        rect.set(x, y, x + width, y + height)
        if (!rect.intersect(0, 0, root.width, root.height)) {
            rect.setEmpty()
            return
        }
        rect.offset(-x, -y)
    }

    fun measure(widthSpec: Int, heightSpec: Int) {
        val isExactly = MeasureSpec.getMode(widthSpec) == MeasureSpec.EXACTLY &&
            MeasureSpec.getMode(heightSpec) == MeasureSpec.EXACTLY
        val matchingSize = isExactly &&
            measuredWidth == MeasureSpec.getSize(widthSpec) &&
            measuredHeight == MeasureSpec.getSize(heightSpec)
        if (layoutRequested || !matchingSize && (widthSpec != lastWidthSpec || heightSpec != lastHeightSpec)) {
            lastWidthSpec = widthSpec
            lastHeightSpec = heightSpec
            measuredSizeSet = false
            onMeasure(widthSpec, heightSpec)
            check(measuredSizeSet) { "${javaClass.name} should call setMeasuredSize() in onMeasure()" }
        }
    }

    protected open fun onMeasure(widthSpec: Int, heightSpec: Int) {
        setMeasuredSize(
            getDefaultSize(suggestedMinimumWidth, widthSpec),
            getDefaultSize(suggestedMinimumHeight, heightSpec),
        )
    }

    protected fun setMeasuredSize(width: Int, height: Int) {
        measuredSizeSet = true
        measuredWidth = width
        measuredHeight = height
    }

    protected open fun onLayout(changeSize: Boolean, left: Int, top: Int, right: Int, bottom: Int) {}

    protected open fun checkLayoutParams(p: LayoutParams): Boolean = true

    protected open fun generateDefaultLayoutParams(): LayoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)

    protected open fun generateLayoutParams(p: LayoutParams): LayoutParams = LayoutParams(p)

    protected open fun onVisibilityChanged(changedView: GLView, visibility: Int) {
        for (component in components) component.onVisibilityChanged(changedView, visibility)
    }

    open fun onAttachToRoot(root: GLRootView?) {
        this.root = root
        for (component in components) component.onAttachToRoot(root)
    }

    open fun onDetachFromRoot() {
        for (component in components) component.onDetachFromRoot()
        root = null
    }

    open fun onPause() {
        for (component in components) component.onPause()
    }

    open fun onResume() {
        for (component in components) component.onResume()
    }

    fun interface OnClickListener {
        fun onClick(view: GLView): Boolean
    }

    fun interface OnLongClickListener {
        fun onLongClick(view: GLView): Boolean
    }

    object MeasureSpec {
        private const val MODE_SHIFT = 30
        const val UNSPECIFIED = 0
        const val EXACTLY = 1 shl MODE_SHIFT
        const val AT_MOST = 2 shl MODE_SHIFT
        private const val MODE_MASK = 0x3 shl MODE_SHIFT

        fun makeMeasureSpec(size: Int, mode: Int): Int = (size and MODE_MASK.inv()) or (mode and MODE_MASK)

        fun getMode(measureSpec: Int): Int = measureSpec and MODE_MASK

        fun getSize(measureSpec: Int): Int = measureSpec and MODE_MASK.inv()
    }

    open class LayoutParams(var width: Int, var height: Int) {
        constructor(source: LayoutParams) : this(source.width, source.height)

        companion object {
            const val MATCH_PARENT = -1
            const val WRAP_CONTENT = -2
        }
    }

    open class GravityLayoutParams(width: Int, height: Int) : LayoutParams(width, height) {
        var gravity = Gravity.NO_GRAVITY

        constructor(source: LayoutParams) : this(source.width, source.height) {
            if (source is GravityLayoutParams) gravity = source.gravity
        }
    }

    companion object {
        const val VISIBLE = 0
        const val INVISIBLE = 1
        const val GONE = 2

        fun getDefaultBegin(size: Int, specSize: Int, paddingBegin: Int, paddingFinish: Int, @Gravity.PositionMode position: Int): Int = when (position) {
            Gravity.POSITION_FINISH -> size - paddingFinish - specSize
            Gravity.POSITION_CENTER -> (size - paddingBegin - paddingFinish) / 2 - specSize / 2 + paddingBegin
            else -> paddingBegin
        }

        fun getDefaultSize(size: Int, measureSpec: Int): Int {
            val specSize = MeasureSpec.getSize(measureSpec)
            return when (MeasureSpec.getMode(measureSpec)) {
                MeasureSpec.EXACTLY -> specSize
                MeasureSpec.AT_MOST -> if (size == 0) specSize else minOf(size, specSize)
                else -> size
            }
        }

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

        fun measureComponent(component: GLView, widthSpec: Int, heightSpec: Int) {
            val lp = checkNotNull(component.layoutParams)
            component.measure(getComponentSpec(widthSpec, lp.width), getComponentSpec(heightSpec, lp.height))
        }

        fun measureAllComponents(parent: GLView, widthSpec: Int, heightSpec: Int) {
            for (i in 0 until parent.componentCount) {
                val component = parent.getComponent(i)
                if (component.visibility != GONE) measureComponent(component, widthSpec, heightSpec)
            }
        }
    }
}
