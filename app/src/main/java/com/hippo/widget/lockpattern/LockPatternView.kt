/*
 * Copyright (C) 2007 The Android Open Source Project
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

package com.hippo.widget.lockpattern

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.os.Parcel
import android.os.Parcelable
import android.os.SystemClock
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.view.animation.Interpolator
import androidx.core.content.ContextCompat
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import androidx.interpolator.view.animation.LinearOutSlowInInterpolator
import com.hippo.ehviewer.R

class LockPatternView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val cells = Array(3) { row -> Array(3) { column -> Cell.of(row, column) } }
    private val dotSize = resources.getDimensionPixelSize(R.dimen.lock_pattern_dot_size)
    private val dotSizeActivated = resources.getDimensionPixelSize(R.dimen.lock_pattern_dot_size_activated)
    private val pathWidth = resources.getDimensionPixelSize(R.dimen.lock_pattern_dot_line_width)
    private val cellStates = Array(3) { row ->
        Array(3) { col ->
            CellState().apply {
                this.row = row
                this.col = col
                radius = (dotSize / 2).toFloat()
            }
        }
    }
    private val paint = Paint().apply {
        isAntiAlias = true
        isDither = true
    }
    private val regularColor = ContextCompat.getColor(context, R.color.lock_pattern_view_regular_color)
    private val errorColor = ContextCompat.getColor(context, R.color.lock_pattern_view_error_color)
    private val successColor = ContextCompat.getColor(context, R.color.lock_pattern_view_success_color)
    private val pathPaint = Paint().apply {
        isAntiAlias = true
        isDither = true
        color = regularColor
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
        strokeWidth = pathWidth.toFloat()
    }
    private val pattern = ArrayList<Cell>(9)
    private val drawLookup = Array(3) { BooleanArray(3) }
    private val currentPath = Path()
    private val invalidateRect = Rect()
    private val tmpInvalidateRect = Rect()
    private val fastOutSlowInInterpolator = FastOutSlowInInterpolator()
    private val linearOutSlowInInterpolator = LinearOutSlowInInterpolator()
    private var listener: OnPatternListener? = null
    private var inProgressX = -1f
    private var inProgressY = -1f
    private var animatingPeriodStart = 0L
    private var displayMode = DisplayMode.Correct
    private var inputEnabled = true
    private var inStealthMode = false
    private var patternInProgress = false
    private var squareWidth = 0f
    private var squareHeight = 0f

    val cellSize: Int get() = pattern.size
    val patternString: String get() = LockPatternUtils.patternToString(pattern)

    init {
        isClickable = true
    }

    fun setOnPatternListener(listener: OnPatternListener?) {
        this.listener = listener
    }

    fun setPattern(displayMode: DisplayMode, pattern: List<Cell>) {
        this.pattern.clear()
        this.pattern.addAll(pattern)
        clearPatternDrawLookup()
        for (cell in pattern) drawLookup[cell.row][cell.column] = true
        setDisplayMode(displayMode)
    }

    fun setDisplayMode(displayMode: DisplayMode) {
        this.displayMode = displayMode
        if (displayMode == DisplayMode.Animate) {
            check(pattern.isNotEmpty()) { "you must have a pattern to animate if you want to set the display mode to animate" }
            animatingPeriodStart = SystemClock.elapsedRealtime()
            val first = pattern[0]
            inProgressX = centerX(first.column)
            inProgressY = centerY(first.row)
            clearPatternDrawLookup()
        }
        invalidate()
    }

    private fun resetPattern() {
        pattern.clear()
        clearPatternDrawLookup()
        displayMode = DisplayMode.Correct
        invalidate()
    }

    private fun clearPatternDrawLookup() {
        for (row in drawLookup) row.fill(false)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        squareWidth = (w - paddingLeft - paddingRight) / 3f
        squareHeight = (h - paddingTop - paddingBottom) / 3f
    }

    private fun resolveMeasured(spec: Int, desired: Int): Int = when (MeasureSpec.getMode(spec)) {
        MeasureSpec.UNSPECIFIED -> desired
        MeasureSpec.AT_MOST -> Math.max(MeasureSpec.getSize(spec), desired)
        else -> MeasureSpec.getSize(spec)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = resolveMeasured(widthMeasureSpec, suggestedMinimumWidth)
        val height = resolveMeasured(heightMeasureSpec, suggestedMinimumHeight)
        val size = Math.min(width, height)
        setMeasuredDimension(size, size)
    }

    private fun detectAndAddHit(x: Float, y: Float): Cell? {
        val row = getHit(y, paddingTop, squareHeight)
        val column = getHit(x, paddingLeft, squareWidth)
        if (row < 0 || column < 0 || drawLookup[row][column]) return null
        val cell = cells[row][column]
        if (pattern.isNotEmpty()) {
            val last = pattern[pattern.size - 1]
            val dRow = cell.row - last.row
            val dColumn = cell.column - last.column
            val divisor = gcd(Math.abs(dRow), Math.abs(dColumn))
            if (divisor > 0) {
                var fillRow = last.row
                var fillColumn = last.column
                for (i in 1 until divisor) {
                    fillRow += dRow / divisor
                    fillColumn += dColumn / divisor
                    if (!drawLookup[fillRow][fillColumn]) addCellToPattern(cells[fillRow][fillColumn])
                }
            }
        }
        addCellToPattern(cell)
        @Suppress("DEPRECATION")
        performHapticFeedback(
            HapticFeedbackConstants.VIRTUAL_KEY,
            HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING or HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING,
        )
        return cell
    }

    private fun getHit(value: Float, padding: Int, square: Float): Int {
        val hitSize = square * 0.6f
        val offset = padding + (square - hitSize) / 2f
        for (i in 0..2) {
            val start = offset + square * i
            if (value >= start && value <= start + hitSize) return i
        }
        return -1
    }

    private fun addCellToPattern(cell: Cell) {
        drawLookup[cell.row][cell.column] = true
        pattern.add(cell)
        if (!inStealthMode) startCellActivatedAnimation(cell)
        listener?.onPatternCellAdded(pattern)
    }

    private fun startCellActivatedAnimation(cell: Cell) {
        val state = cellStates[cell.row][cell.column]
        startRadiusAnimation((dotSize / 2).toFloat(), (dotSizeActivated / 2).toFloat(), 96, linearOutSlowInInterpolator, state) {
            startRadiusAnimation((dotSizeActivated / 2).toFloat(), (dotSize / 2).toFloat(), 192, fastOutSlowInInterpolator, state, null)
        }
        startLineEndAnimation(state, inProgressX, inProgressY, centerX(cell.column), centerY(cell.row))
    }

    private fun startLineEndAnimation(state: CellState, startX: Float, startY: Float, targetX: Float, targetY: Float) {
        val animator = ValueAnimator.ofFloat(0f, 1f)
        animator.addUpdateListener {
            val t = it.animatedValue as Float
            state.lineEndX = (1 - t) * startX + t * targetX
            state.lineEndY = (1 - t) * startY + t * targetY
            invalidate()
        }
        animator.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                state.lineAnimator = null
            }
        })
        animator.interpolator = fastOutSlowInInterpolator
        animator.duration = 100
        animator.start()
        state.lineAnimator = animator
    }

    private fun startRadiusAnimation(start: Float, end: Float, duration: Long, interpolator: Interpolator, state: CellState, endAction: (() -> Unit)?) {
        val animator = ValueAnimator.ofFloat(start, end)
        animator.addUpdateListener {
            state.radius = it.animatedValue as Float
            invalidate()
        }
        if (endAction != null) {
            animator.addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) = endAction()
            })
        }
        animator.interpolator = interpolator
        animator.duration = duration
        animator.start()
    }

    override fun onHoverEvent(event: MotionEvent): Boolean {
        val manager = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        if (manager.isTouchExplorationEnabled) {
            val action = event.action
            when (action) {
                MotionEvent.ACTION_HOVER_ENTER -> event.action = MotionEvent.ACTION_DOWN
                MotionEvent.ACTION_HOVER_MOVE -> event.action = MotionEvent.ACTION_MOVE
                MotionEvent.ACTION_HOVER_EXIT -> event.action = MotionEvent.ACTION_UP
            }
            onTouchEvent(event)
            event.action = action
        }
        return super.onHoverEvent(event)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!inputEnabled || !isEnabled) return false
        when (event.action) {
            MotionEvent.ACTION_DOWN -> handleActionDown(event)
            MotionEvent.ACTION_MOVE -> handleActionMove(event)
            MotionEvent.ACTION_UP -> handleActionUp()
            MotionEvent.ACTION_CANCEL -> if (patternInProgress) {
                patternInProgress = false
                resetPattern()
                listener?.onPatternCleared()
            }
            else -> return false
        }
        return true
    }

    @Suppress("DEPRECATION")
    private fun handleActionDown(event: MotionEvent) {
        resetPattern()
        val x = event.x
        val y = event.y
        val hit = detectAndAddHit(x, y)
        if (hit != null) {
            patternInProgress = true
            displayMode = DisplayMode.Correct
            listener?.onPatternStart()
        } else if (patternInProgress) {
            patternInProgress = false
            listener?.onPatternCleared()
        }
        if (hit != null) {
            val xCenter = centerX(hit.column)
            val yCenter = centerY(hit.row)
            invalidate(
                (xCenter - squareWidth / 2f).toInt(),
                (yCenter - squareHeight / 2f).toInt(),
                (xCenter + squareWidth / 2f).toInt(),
                (yCenter + squareHeight / 2f).toInt(),
            )
        }
        inProgressX = x
        inProgressY = y
    }

    @Suppress("DEPRECATION")
    private fun handleActionMove(event: MotionEvent) {
        val radius = pathWidth.toFloat()
        val historySize = event.historySize
        tmpInvalidateRect.setEmpty()
        var invalidateNow = false
        for (i in 0..historySize) {
            val x = if (i < historySize) event.getHistoricalX(i) else event.x
            val y = if (i < historySize) event.getHistoricalY(i) else event.y
            val hit = detectAndAddHit(x, y)
            val patternSize = pattern.size
            if (hit != null && patternSize == 1) {
                patternInProgress = true
                listener?.onPatternStart()
            }
            if (Math.abs(x - inProgressX) > 0f || Math.abs(y - inProgressY) > 0f) invalidateNow = true
            if (patternInProgress && patternSize > 0) {
                val last = pattern[patternSize - 1]
                val lastX = centerX(last.column)
                val lastY = centerY(last.row)
                var left = Math.min(lastX, x) - radius
                var right = Math.max(lastX, x) + radius
                var top = Math.min(lastY, y) - radius
                var bottom = Math.max(lastY, y) + radius
                if (hit != null) {
                    val hitX = centerX(hit.column)
                    val hitY = centerY(hit.row)
                    left = Math.min(hitX - squareWidth * 0.5f, left)
                    right = Math.max(hitX + squareWidth * 0.5f, right)
                    top = Math.min(hitY - squareHeight * 0.5f, top)
                    bottom = Math.max(hitY + squareHeight * 0.5f, bottom)
                }
                tmpInvalidateRect.union(Math.round(left), Math.round(top), Math.round(right), Math.round(bottom))
            }
        }
        inProgressX = event.x
        inProgressY = event.y
        if (invalidateNow) {
            invalidateRect.union(tmpInvalidateRect)
            invalidate(invalidateRect)
            invalidateRect.set(tmpInvalidateRect)
        }
    }

    private fun handleActionUp() {
        if (pattern.isNotEmpty()) {
            patternInProgress = false
            for (row in cellStates) {
                for (state in row) {
                    if (state.lineAnimator != null) {
                        state.lineAnimator!!.cancel()
                        state.lineEndX = Float.MIN_VALUE
                        state.lineEndY = Float.MIN_VALUE
                    }
                }
            }
            listener?.onPatternDetected(pattern)
            invalidate()
        }
    }

    private fun centerX(column: Int): Float = paddingLeft + column * squareWidth + squareWidth / 2f

    private fun centerY(row: Int): Float = paddingTop + row * squareHeight + squareHeight / 2f

    override fun onDraw(canvas: Canvas) {
        val count = pattern.size
        if (displayMode == DisplayMode.Animate) {
            val oneCycle = (count + 1) * MILLIS_PER_CIRCLE
            val spot = (SystemClock.elapsedRealtime() - animatingPeriodStart).toInt() % oneCycle
            val circles = spot / MILLIS_PER_CIRCLE
            clearPatternDrawLookup()
            for (i in 0 until circles) {
                val cell = pattern[i]
                drawLookup[cell.row][cell.column] = true
            }
            if (circles > 0 && circles < count) {
                val fraction = (spot % MILLIS_PER_CIRCLE).toFloat() / MILLIS_PER_CIRCLE
                val current = pattern[circles - 1]
                val next = pattern[circles]
                val x = centerX(current.column)
                val y = centerY(current.row)
                inProgressX = x + fraction * (centerX(next.column) - x)
                inProgressY = y + fraction * (centerY(next.row) - y)
            }
            invalidate()
        }
        currentPath.rewind()
        for (row in 0..2) {
            val y = centerY(row)
            for (column in 0..2) {
                val state = cellStates[row][column]
                paint.color = currentColor(drawLookup[row][column])
                paint.alpha = (state.alpha * 255).toInt()
                canvas.drawCircle(centerX(column).toInt().toFloat(), y.toInt() + state.translationY, state.radius, paint)
            }
        }
        if (!inStealthMode) {
            pathPaint.color = currentColor(true)
            pathPaint.alpha = 255
            var anyCircles = false
            var lastX = 0f
            var lastY = 0f
            for (i in 0 until count) {
                val cell = pattern[i]
                if (!drawLookup[cell.row][cell.column]) break
                anyCircles = true
                val x = centerX(cell.column)
                val y = centerY(cell.row)
                if (i != 0) {
                    val state = cellStates[cell.row][cell.column]
                    currentPath.rewind()
                    currentPath.moveTo(lastX, lastY)
                    if (state.lineEndX != Float.MIN_VALUE && state.lineEndY != Float.MIN_VALUE) {
                        currentPath.lineTo(state.lineEndX, state.lineEndY)
                    } else {
                        currentPath.lineTo(x, y)
                    }
                    canvas.drawPath(currentPath, pathPaint)
                }
                lastX = x
                lastY = y
            }
            if ((patternInProgress || displayMode == DisplayMode.Animate) && anyCircles) {
                currentPath.rewind()
                currentPath.moveTo(lastX, lastY)
                currentPath.lineTo(inProgressX, inProgressY)
                val dx = inProgressX - lastX
                val dy = inProgressY - lastY
                val dist = Math.sqrt((dx * dx + dy * dy).toDouble()).toFloat()
                val alpha = Math.min(1f, Math.max(0f, (dist / squareWidth - 0.3f) * 4f))
                pathPaint.alpha = (alpha * 255f).toInt()
                canvas.drawPath(currentPath, pathPaint)
            }
        }
    }

    private fun currentColor(partOfPattern: Boolean): Int = when {
        !partOfPattern || inStealthMode || patternInProgress -> regularColor
        displayMode == DisplayMode.Wrong -> errorColor
        else -> successColor
    }

    override fun onSaveInstanceState(): Parcelable = SavedState(
        super.onSaveInstanceState(),
        LockPatternUtils.patternToString(pattern),
        displayMode.ordinal,
        inputEnabled,
        inStealthMode,
    )

    override fun onRestoreInstanceState(state: Parcelable) {
        val saved = state as SavedState
        super.onRestoreInstanceState(saved.superState)
        setPattern(DisplayMode.Correct, LockPatternUtils.stringToPattern(saved.serializedPattern))
        displayMode = DisplayMode.entries[saved.displayMode]
        inputEnabled = saved.inputEnabled
        inStealthMode = saved.inStealthMode
    }

    enum class DisplayMode { Correct, Animate, Wrong }

    interface OnPatternListener {
        fun onPatternStart()
        fun onPatternCleared()
        fun onPatternCellAdded(pattern: List<Cell>)
        fun onPatternDetected(pattern: List<Cell>)
    }

    class Cell private constructor(internal val row: Int, internal val column: Int) {
        fun getRow(): Int = row
        fun getColumn(): Int = column
        override fun toString(): String = "(row=$row,clmn=$column)"

        companion object {
            private val cells = Array(3) { row -> Array(3) { column -> Cell(row, column) } }

            @JvmStatic
            @Synchronized
            fun of(row: Int, column: Int): Cell {
                require(row in 0..2) { "row must be in range 0-2" }
                require(column in 0..2) { "column must be in range 0-2" }
                return cells[row][column]
            }
        }
    }

    class CellState {
        @JvmField var lineEndX = Float.MIN_VALUE

        @JvmField var lineEndY = Float.MIN_VALUE

        @JvmField var lineAnimator: ValueAnimator? = null
        internal var row = 0
        internal var col = 0
        internal var radius = 0f
        internal var translationY = 0f
        internal var alpha = 1f
    }

    private class SavedState : BaseSavedState {
        val serializedPattern: String
        val displayMode: Int
        val inputEnabled: Boolean
        val inStealthMode: Boolean

        constructor(superState: Parcelable?, pattern: String, mode: Int, inputEnabled: Boolean, stealth: Boolean) : super(superState) {
            serializedPattern = pattern
            displayMode = mode
            this.inputEnabled = inputEnabled
            inStealthMode = stealth
        }

        @SuppressLint("ParcelClassLoader")
        constructor(source: Parcel) : super(source) {
            serializedPattern = source.readString()!!
            displayMode = source.readInt()
            inputEnabled = source.readValue(null) as Boolean
            inStealthMode = source.readValue(null) as Boolean
        }

        override fun writeToParcel(dest: Parcel, flags: Int) {
            super.writeToParcel(dest, flags)
            dest.writeString(serializedPattern)
            dest.writeInt(displayMode)
            dest.writeValue(inputEnabled)
            dest.writeValue(inStealthMode)
        }

        companion object {
            @JvmField
            val CREATOR: Parcelable.Creator<SavedState> = object : Parcelable.Creator<SavedState> {
                override fun createFromParcel(source: Parcel): SavedState = SavedState(source)
                override fun newArray(size: Int): Array<SavedState?> = arrayOfNulls(size)
            }
        }
    }

    companion object {
        private const val MILLIS_PER_CIRCLE = 700

        private fun gcd(a: Int, b: Int): Int {
            var x = a
            var y = b
            while (y != 0) {
                val remainder = x % y
                x = y
                y = remainder
            }
            return x
        }
    }
}
