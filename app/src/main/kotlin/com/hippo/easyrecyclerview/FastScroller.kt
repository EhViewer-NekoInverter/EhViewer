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
package com.hippo.easyrecyclerview

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ObjectAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.os.Handler
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.core.content.withStyledAttributes
import androidx.core.graphics.withTranslation
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.RecyclerView.AdapterDataObserver
import com.hippo.ehviewer.R
import com.hippo.yorozuya.AnimationUtils
import com.hippo.yorozuya.LayoutUtils
import com.hippo.yorozuya.MathUtils
import com.hippo.yorozuya.SimpleHandler
import kotlin.math.abs

class FastScroller @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(
    context,
    attrs,
    defStyleAttr,
) {
    private val simpleHandler: Handler = SimpleHandler.instance
    private var draggable = false
    private var minHandlerHeight = 0
    private var recyclerView: RecyclerView? = null
    private var scrollChangeListener: RecyclerView.OnScrollListener? = null
    private var adapter: RecyclerView.Adapter<*>? = null
    private var adapterDataObserver: AdapterDataObserver? = null
    private var handlerDrawable: Drawable? = null
    private var handlerOffset = INVALID
    private var handlerHeight = INVALID
    private var downX = INVALID.toFloat()
    private var downY = INVALID.toFloat()
    private var lastMotionY = INVALID.toFloat()
    private var dragged = false
    private var cantDrag = false
    private var touchSlop = 0
    private var dragListener: OnDragHandlerListener? = null
    private lateinit var showAnimator: ObjectAnimator
    private lateinit var hideAnimator: ObjectAnimator
    private val hideRunnable = Runnable { hideAnimator.start() }

    init {
        init(context, attrs, defStyleAttr)
    }

    private fun init(context: Context, attrs: AttributeSet?, defStyleAttr: Int) {
        context.withStyledAttributes(attrs, R.styleable.FastScroller, defStyleAttr, 0) {
            handlerDrawable = getDrawable(R.styleable.FastScroller_handler)
            draggable = getBoolean(R.styleable.FastScroller_draggable, true)
        }
        alpha = 0f
        visibility = INVISIBLE
        minHandlerHeight = LayoutUtils.dpToPx(context, MIN_HANDLER_HEIGHT_DP.toFloat())
        touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        showAnimator = ObjectAnimator.ofFloat(this, "alpha", 1f).apply {
            interpolator = AnimationUtils.fastSlowInterpolator
            duration = SCROLL_BAR_FADE_DURATION.toLong()
        }
        hideAnimator = ObjectAnimator.ofFloat(this, "alpha", 0f).apply {
            interpolator = AnimationUtils.slowFastInterpolator
            duration = SCROLL_BAR_FADE_DURATION.toLong()
        }
        hideAnimator.addListener(object : AnimatorListenerAdapter() {
            private var canceled = false

            override fun onAnimationCancel(animation: Animator) {
                canceled = true
            }

            override fun onAnimationEnd(animation: Animator) {
                if (canceled) {
                    canceled = false
                } else {
                    visibility = INVISIBLE
                }
            }
        })
    }

    fun setOnDragHandlerListener(listener: OnDragHandlerListener?) {
        dragListener = listener
    }

    private fun updatePosition(show: Boolean) {
        val recyclerView = recyclerView ?: return
        val height = height - paddingTop - paddingBottom
        val offset = recyclerView.computeVerticalScrollOffset()
        val extent = recyclerView.computeVerticalScrollExtent()
        val range = recyclerView.computeVerticalScrollRange()
        if (height <= 0 || extent >= range || extent <= 0) {
            return
        }
        val endHeight = (height * extent / range).coerceAtLeast(minHandlerHeight)
        val endOffset = (height.toLong() * offset / range).coerceAtMost((height - endHeight).toLong())
        handlerOffset = (endOffset + paddingTop).toInt()
        handlerHeight = endHeight
        if (show) {
            if (hideAnimator.isRunning) {
                hideAnimator.cancel()
                showAnimator.start()
            } else if (visibility != VISIBLE && !showAnimator.isRunning) {
                visibility = VISIBLE
                showAnimator.start()
            }
            simpleHandler.removeCallbacks(hideRunnable)
            if (!dragged) {
                simpleHandler.postDelayed(hideRunnable, SCROLL_BAR_DELAY.toLong())
            }
        }
    }

    fun setHandlerDrawable(drawable: Drawable?) {
        handlerDrawable = drawable
        invalidate()
    }

    var isDraggable: Boolean
        get() = draggable
        set(draggable) {
            this.draggable = draggable
            if (dragged) {
                dragged = false
            }
            simpleHandler.removeCallbacks(hideRunnable)
            hideRunnable.run()
        }

    val isAttached: Boolean
        get() = recyclerView != null

    fun attachToRecyclerView(recyclerView: RecyclerView?) {
        if (recyclerView == null) {
            return
        }
        check(this.recyclerView == null) {
            "The FastScroller is already attached to a RecyclerView, " +
                "call detachFromRecyclerView first"
        }
        this.recyclerView = recyclerView
        val listener = object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                updatePosition(true)
                invalidate()
            }
        }
        scrollChangeListener = listener
        recyclerView.addOnScrollListener(listener)
        adapter = recyclerView.adapter
        adapter?.let { currentAdapter ->
            val observer = object : AdapterDataObserver() {
                override fun onItemRangeChanged(positionStart: Int, itemCount: Int) {
                    super.onItemRangeChanged(positionStart, itemCount)
                    updatePosition(false)
                    invalidate()
                }

                override fun onItemRangeChanged(positionStart: Int, itemCount: Int, payload: Any?) {
                    super.onItemRangeChanged(positionStart, itemCount, payload)
                    updatePosition(false)
                    invalidate()
                }

                override fun onItemRangeInserted(positionStart: Int, itemCount: Int) {
                    super.onItemRangeInserted(positionStart, itemCount)
                    updatePosition(false)
                    invalidate()
                }

                override fun onItemRangeRemoved(positionStart: Int, itemCount: Int) {
                    super.onItemRangeRemoved(positionStart, itemCount)
                    updatePosition(false)
                    invalidate()
                }

                override fun onItemRangeMoved(fromPosition: Int, toPosition: Int, itemCount: Int) {
                    super.onItemRangeMoved(fromPosition, toPosition, itemCount)
                    updatePosition(false)
                    invalidate()
                }
            }
            adapterDataObserver = observer
            currentAdapter.registerAdapterDataObserver(observer)
        }
    }

    fun detachFromRecyclerView() {
        scrollChangeListener?.let {
            recyclerView?.removeOnScrollListener(it)
        }
        recyclerView = null
        scrollChangeListener = null
        adapterDataObserver?.let {
            adapter?.unregisterAdapterDataObserver(it)
        }
        adapter = null
        adapterDataObserver = null
        alpha = 0f
        visibility = INVISIBLE
    }

    override fun onDraw(canvas: Canvas) {
        if (recyclerView == null || handlerDrawable == null) {
            return
        }
        if (handlerHeight == INVALID) {
            updatePosition(false)
        }
        if (handlerHeight == INVALID) {
            return
        }
        handlerDrawable?.let { drawable ->
            canvas.withTranslation(paddingLeft.toFloat(), handlerOffset.toFloat()) {
                drawable.setBounds(0, 0, width - paddingLeft - paddingRight, handlerHeight)
                drawable.draw(canvas)
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val recyclerView = recyclerView
        if (!draggable || visibility != VISIBLE || recyclerView == null || handlerHeight == INVALID) {
            return false
        }
        val action = event.action
        if (action == MotionEvent.ACTION_DOWN) {
            cantDrag = false
        }
        if (cantDrag) {
            return false
        }
        when (action) {
            MotionEvent.ACTION_DOWN -> {
                dragged = false
                downX = event.x
                downY = event.y
                if (downY < handlerOffset || downY > handlerOffset + handlerHeight) {
                    cantDrag = true
                    return false
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragged) {
                    val x = event.x
                    val y = event.y
                    // Check touch slop
                    if (MathUtils.dist(x, y, downX, downY) < touchSlop) {
                        return true
                    }
                    if (abs((x - downX).toDouble()) > abs((y - downY).toDouble()) ||
                        y < handlerOffset ||
                        y > handlerOffset + handlerHeight
                    ) {
                        cantDrag = true
                        return false
                    } else {
                        dragged = true
                        simpleHandler.removeCallbacks(hideRunnable)
                        // Update lastMotionY
                        lastMotionY =
                            if (downY < handlerOffset || downY >= handlerOffset + handlerHeight) {
                                // the point out of handler, make the point in handler center
                                handlerOffset + handlerHeight.toFloat() / 2
                            } else {
                                downY
                            }
                        // Notify
                        dragListener?.onStartDragHandler()
                    }
                }
                val range = recyclerView.computeVerticalScrollRange()
                if (range <= 0) {
                    return true
                }
                val y = event.y
                val scroll =
                    (range * (y - lastMotionY) / (height - paddingTop - paddingBottom)).toInt()
                recyclerView.scrollBy(0, scroll)
                lastMotionY = y
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                // Notify
                if (dragged) {
                    dragListener?.onEndDragHandler()
                }
                dragged = false
                simpleHandler.postDelayed(hideRunnable, SCROLL_BAR_DELAY.toLong())
            }
        }
        return true
    }

    interface OnDragHandlerListener {
        fun onStartDragHandler()
        fun onEndDragHandler()
    }

    companion object {
        private const val INVALID = -1
        private const val SCROLL_BAR_FADE_DURATION = 500
        private const val SCROLL_BAR_DELAY = 1500
        private const val MIN_HANDLER_HEIGHT_DP = 48
    }
}
