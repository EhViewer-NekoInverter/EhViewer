/*
 * Copyright (C) 2015 Hippo Seven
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

package com.hippo.ehviewer.widget

import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.graphics.withSave
import com.hippo.ehviewer.R
import kotlin.math.ceil

class SimpleRatingView : View {
    private val starDrawable = requireNotNull(ContextCompat.getDrawable(context, R.drawable.v_star_x16))
    private val starHalfDrawable = requireNotNull(ContextCompat.getDrawable(context, R.drawable.v_star_half_x16))
    private val starOutlineDrawable = requireNotNull(ContextCompat.getDrawable(context, R.drawable.v_star_outline_x16))
    private val ratingSize = resources.getDimensionPixelOffset(R.dimen.rating_size)
    private val ratingInterval = resources.getDimensionPixelOffset(R.dimen.rating_interval)
    private var ratingInt = 0

    var rating = 0f
        set(value) {
            if (field != value) {
                field = value
                val newRatingInt = ceil(value * 2f).toInt().coerceIn(0, 10)
                if (ratingInt != newRatingInt) {
                    ratingInt = newRatingInt
                    invalidate()
                }
            }
        }

    constructor(context: Context) : super(context)
    constructor(context: Context, attrs: AttributeSet?) : super(context, attrs)
    constructor(context: Context, attrs: AttributeSet?, defStyleAttr: Int) : super(context, attrs, defStyleAttr)

    init {
        starDrawable.setBounds(0, 0, ratingSize, ratingSize)
        starHalfDrawable.setBounds(0, 0, ratingSize, ratingSize)
        starOutlineDrawable.setBounds(0, 0, ratingSize, ratingSize)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(ratingSize * 5 + ratingInterval * 4, ratingSize)
    }

    override fun onDraw(canvas: Canvas) {
        val step = (ratingSize + ratingInterval).toFloat()
        var numStar = ratingInt / 2
        val numStarHalf = ratingInt % 2
        canvas.withSave {
            repeat(numStar) {
                starDrawable.draw(this)
                translate(step, 0f)
            }
            if (numStarHalf == 1) {
                starHalfDrawable.draw(this)
                translate(step, 0f)
            }
            repeat(5 - numStar - numStarHalf) {
                starOutlineDrawable.draw(this)
                translate(step, 0f)
            }
        }
    }
}
