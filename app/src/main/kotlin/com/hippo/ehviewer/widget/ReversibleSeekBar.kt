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

package com.hippo.ehviewer.widget

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import android.view.MotionEvent
import androidx.appcompat.widget.AppCompatSeekBar

open class ReversibleSeekBar : AppCompatSeekBar {
    private var reverse = false

    constructor(context: Context) : super(context)
    constructor(context: Context, attrs: AttributeSet?) : super(context, attrs)
    constructor(context: Context, attrs: AttributeSet?, defStyleAttr: Int) : super(context, attrs, defStyleAttr)

    open fun setReverse(reverse: Boolean) {
        this.reverse = reverse
        invalidate()
    }

    override fun draw(canvas: Canvas) {
        val reverse = reverse
        val saveCount = if (reverse) {
            canvas.save().also { canvas.scale(-1f, 1f, width / 2f, height / 2f) }
        } else {
            0
        }
        super.draw(canvas)
        if (reverse) canvas.restoreToCount(saveCount)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val reverse = reverse
        val x = if (reverse) event.x else 0f
        val y = if (reverse) event.y else 0f
        if (reverse) event.setLocation(width - x, y)
        val result = super.onTouchEvent(event)
        if (reverse) event.setLocation(x, y)
        return result
    }
}
