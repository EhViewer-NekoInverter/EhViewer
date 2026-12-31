/*
 * Copyright 2015 Hippo Seven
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

package com.hippo.widget

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.util.AttributeSet
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.PopupWindow
import android.widget.RelativeLayout
import androidx.appcompat.widget.AppCompatImageView
import androidx.core.graphics.drawable.DrawableCompat
import androidx.core.graphics.withTranslation
import com.hippo.ehviewer.R
import com.hippo.yorozuya.AnimationUtils
import com.hippo.yorozuya.LayoutUtils
import com.hippo.yorozuya.MathUtils
import com.hippo.yorozuya.SimpleHandler
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class Slider @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {
    private val leftRect = RectF()
    private val rightRect = RectF()
    private val location = IntArray(2)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private lateinit var bgPaint: Paint
    private lateinit var popup: PopupWindow
    private lateinit var bubble: BubbleView
    private var start = 0
    private var end = 0
    private var percent = 0f
    private var drawProgress = 0
    private var drawPercent = 0f
    private var targetProgress = 0
    private var thickness = 0f
    private var radius = 0f
    private var charWidth = 0f
    private var charHeight = 0f
    private var bubbleWidth = 0
    private var bubbleHeight = 0
    private var bubbleMinWidth = 0
    private var bubbleMinHeight = 0
    private var popupX = 0
    private var popupY = 0
    private var popupWidth = 0
    private var reverse = false
    private var showBubble = false
    private var drawBubbleScale = 0f
    private lateinit var progressAnimation: ValueAnimator
    private lateinit var bubbleScaleAnimation: ValueAnimator
    private var listener: OnSetProgressListener? = null
    private var checkForShowBubble: Runnable? = null
    private var currentProgress = 0

    var progress: Int
        get() = currentProgress
        set(value) {
            val newProgress = MathUtils.clamp(value, start, end)
            val oldProgress = currentProgress
            if (currentProgress != newProgress) {
                currentProgress = newProgress
                percent = MathUtils.delerp(start, end, currentProgress)
                targetProgress = newProgress
                if (!::progressAnimation.isInitialized) {
                    drawPercent = percent
                    drawProgress = currentProgress
                    updateBubblePosition()
                    bubble.setProgress(drawProgress)
                } else {
                    startProgressAnimation(percent)
                }
                invalidate()
            }
            listener?.onSetProgress(this, newProgress, oldProgress, byUser = false, confirm = true)
        }

    init {
        init(context, attrs)
    }

    @Suppress("DEPRECATION")
    private fun init(context: Context, attrs: AttributeSet?) {
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
        bubbleMinWidth = resources.getDimensionPixelOffset(R.dimen.slider_bubble_width)
        bubbleMinHeight = resources.getDimensionPixelOffset(R.dimen.slider_bubble_height)
        bubble = BubbleView(context, textPaint).apply {
            scaleX = 0f
            scaleY = 0f
        }
        val layout = RelativeLayout(context).apply {
            addView(bubble)
            setBackgroundDrawable(null)
        }
        popup = PopupWindow(layout).apply {
            isOutsideTouchable = false
            isTouchable = false
            isFocusable = false
        }
        val a = context.obtainStyledAttributes(attrs, R.styleable.Slider)
        try {
            textPaint.color = a.getColor(R.styleable.Slider_textColor, Color.WHITE)
            textPaint.textSize = a.getDimensionPixelSize(R.styleable.Slider_textSize, 12).toFloat()
            updateTextSize()
            setRange(a.getInteger(R.styleable.Slider_start, 0), a.getInteger(R.styleable.Slider_end, 0))
            progress = a.getInteger(R.styleable.Slider_slider_progress, 0)
            thickness = a.getDimension(R.styleable.Slider_thickness, 2f)
            radius = a.getDimension(R.styleable.Slider_radius, 6f)
            setColor(a.getColor(R.styleable.Slider_color, Color.BLACK))
            bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (a.getBoolean(R.styleable.Slider_dark, false)) 0x4dffffff else 0x42000000
            }
        } finally {
            a.recycle()
        }
        progressAnimation = ValueAnimator().apply {
            interpolator = AnimationUtils.fastSlowInterpolator
            addUpdateListener {
                drawPercent = it.animatedValue as Float
                drawProgress = MathUtils.lerp(start.toFloat(), end.toFloat(), drawPercent).roundToInt()
                updateBubblePosition()
                bubble.setProgress(drawProgress)
                invalidate()
            }
        }
        bubbleScaleAnimation = ValueAnimator().apply {
            addUpdateListener {
                drawBubbleScale = it.animatedValue as Float
                bubble.scaleX = drawBubbleScale
                bubble.scaleY = drawBubbleScale
                invalidate()
            }
        }
    }

    private fun updateTextSize() {
        val widths = FloatArray(CHARACTERS.size)
        paint.getTextWidths(CHARACTERS, 0, CHARACTERS.size, widths)
        charWidth = 0f
        for (width in widths) charWidth = max(charWidth, width)
        val fm = paint.fontMetrics
        charHeight = fm.bottom - fm.top
    }

    private fun updateBubbleSize() {
        val oldWidth = bubbleWidth
        val oldHeight = bubbleHeight
        bubbleWidth = max(bubbleMinWidth.toFloat(), end.toString().length * charWidth + LayoutUtils.dpToPx(context, 8f)).toInt()
        bubbleHeight = max(bubbleMinHeight.toFloat(), charHeight + LayoutUtils.dpToPx(context, 8f)).toInt()
        if (oldWidth != bubbleWidth && oldHeight != bubbleHeight) {
            val lp = bubble.layoutParams as RelativeLayout.LayoutParams
            lp.width = bubbleWidth
            lp.height = bubbleHeight
            bubble.layoutParams = lp
        }
    }

    private fun updatePopup() {
        getLocationInWindow(location)
        popupWidth = (width - radius - radius + bubbleWidth).toInt()
        popupX = (location[0] + radius - bubbleWidth.toFloat() / 2).toInt()
        popupY = (
            location[1] - bubbleHeight + paddingTop +
                (height - paddingTop - paddingBottom).toFloat() / 2 -
                radius - LayoutUtils.dpToPx(context, 2f)
            ).toInt()
        popup.update(popupX, popupY, popupWidth, bubbleHeight, false)
    }

    private fun updateBubblePosition() {
        bubble.x = (popupWidth - bubbleWidth) * if (reverse) 1f - drawPercent else drawPercent
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updatePopup()
        updateBubblePosition()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        popup.showAtLocation(this, Gravity.TOP or Gravity.START, popupX, popupY)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        popup.dismiss()
    }

    private fun startProgressAnimation(percent: Float) {
        val animation = progressAnimation
        val currentValue = if (animation.isRunning) {
            animation.currentPlayTime = animation.currentPlayTime
            animation.animatedValue as? Float ?: drawPercent
        } else {
            drawPercent
        }
        animation.cancel()
        animation.setFloatValues(currentValue, percent)
        animation.duration = min(500, (50 * width * abs(currentValue - percent)).toLong())
        animation.start()
    }

    private fun setShowBubble(show: Boolean) {
        if (showBubble != show) {
            showBubble = show
            bubbleScaleAnimation.cancel()
            val target = if (show) 1f else 0f
            bubbleScaleAnimation.setFloatValues(drawBubbleScale, target)
            bubbleScaleAnimation.interpolator = if (show) AnimationUtils.fastSlowInterpolator else AnimationUtils.slowFastInterpolator
            bubbleScaleAnimation.duration = (300 * abs(drawBubbleScale - target)).toLong()
            bubbleScaleAnimation.start()
        }
    }

    fun setColor(color: Int) {
        paint.color = color
        bubble.setColor(color)
        invalidate()
    }

    fun setRange(start: Int, end: Int) {
        this.start = start
        this.end = end
        progress = progress
        updateBubbleSize()
    }

    fun setReverse(reverse: Boolean) {
        if (this.reverse != reverse) {
            this.reverse = reverse
            invalidate()
        }
    }

    fun setOnSetProgressListener(listener: OnSetProgressListener?) {
        this.listener = listener
    }

    override fun onDraw(canvas: Canvas) {
        if (width < LayoutUtils.dpToPx(context, 24f)) {
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        } else {
            val halfThickness = thickness / 2
            canvas.withTranslation(
                0f,
                paddingTop + (height - paddingTop - paddingBottom).toFloat() / 2,
            ) {
                val currentX =
                    paddingLeft + radius + (width - radius - radius - paddingLeft - paddingRight) *
                        (if (reverse) 1f - drawPercent else drawPercent)
                leftRect.set(paddingLeft + radius, -halfThickness, currentX, halfThickness)
                rightRect.set(
                    currentX,
                    -halfThickness,
                    width - paddingRight - radius,
                    halfThickness,
                )
                if (reverse) {
                    canvas.drawRect(rightRect, paint)
                    canvas.drawRect(leftRect, bgPaint)
                } else {
                    canvas.drawRect(leftRect, paint)
                    canvas.drawRect(rightRect, bgPaint)
                }
                val scale = 1f - drawBubbleScale
                if (scale != 0f) {
                    canvas.scale(scale, scale, currentX, 0f)
                    canvas.drawCircle(currentX, 0f, radius, paint)
                }
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val action = event.action
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE ||
            action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL
        ) {
            if (action == MotionEvent.ACTION_DOWN) listener?.onFingerDown()
            if (action == MotionEvent.ACTION_UP) listener?.onFingerUp()
            val x = event.x
            var value = MathUtils.lerp(
                start.toFloat(),
                end.toFloat(),
                MathUtils.clamp(
                    (if (reverse) width - paddingLeft - radius - x else x - radius - paddingLeft) /
                        (width - radius - radius - paddingLeft - paddingRight),
                    0f,
                    1f,
                ),
            ).roundToInt()
            var newPercent = MathUtils.delerp(start, end, value)
            if (action == MotionEvent.ACTION_CANCEL) {
                value = progress
                newPercent = percent
            }
            if (targetProgress != value) {
                targetProgress = value
                startProgressAnimation(newPercent)
                listener?.onSetProgress(this, progress, value, byUser = true, confirm = false)
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                checkForShowBubble?.let { SimpleHandler.instance.removeCallbacks(it) }
                setShowBubble(false)
            } else if (action == MotionEvent.ACTION_DOWN) {
                val runnable = checkForShowBubble ?: Runnable { setShowBubble(true) }.also { checkForShowBubble = it }
                SimpleHandler.instance.postDelayed(runnable, ViewConfiguration.getTapTimeout().toLong())
            }
            if (action == MotionEvent.ACTION_UP) {
                val oldProgress = progress
                if (progress != value) {
                    currentProgress = value
                    percent = drawPercent
                }
                listener?.onSetProgress(this, value, oldProgress, byUser = true, confirm = true)
            }
        }
        return true
    }

    interface OnSetProgressListener {
        fun onSetProgress(slider: Slider, newProgress: Int, oldProgress: Int, byUser: Boolean, confirm: Boolean)
        fun onFingerDown()
        fun onFingerUp()
    }

    @SuppressLint("ViewConstructor")
    private class BubbleView(context: Context, private val textPaint: Paint) : AppCompatImageView(context) {
        private val bubbleDrawable = run {
            setImageResource(R.drawable.v_slider_bubble)
            DrawableCompat.wrap(drawable).also { setImageDrawable(it) }
        }
        private val rect = Rect()
        private var progressString = ""

        fun setColor(color: Int) = DrawableCompat.setTint(bubbleDrawable, color)

        fun setProgress(progress: Int) {
            val text = progress.toString()
            if (text != progressString) {
                progressString = text
                textPaint.getTextBounds(text, 0, text.length, rect)
                invalidate()
            }
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            pivotX = w.toFloat() / 2
            pivotY = h.toFloat()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val y = (height * (26f / 2f / 32f) + rect.height().toFloat() / 2).toInt()
            canvas.drawText(progressString, (width / 2).toFloat(), y.toFloat(), textPaint)
        }
    }

    companion object {
        private val CHARACTERS = "0123456789".toCharArray()
    }
}
