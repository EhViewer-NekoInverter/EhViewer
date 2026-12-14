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

package com.hippo.widget

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.util.AttributeSet
import android.widget.ListView
import com.hippo.ehviewer.R

class IndicatingListView : ListView {
    private val paint = Paint()
    private val temp = Rect()
    private var indicatorHeight = 0

    constructor(context: Context) : super(context) {
        init(context, null)
    }

    constructor(context: Context, attrs: AttributeSet?) : super(context, attrs) {
        init(context, attrs)
    }

    constructor(context: Context, attrs: AttributeSet?, defStyleAttr: Int) : super(context, attrs, defStyleAttr) {
        init(context, attrs)
    }

    @SuppressLint("CustomViewStyleable")
    private fun init(context: Context, attrs: AttributeSet?) {
        val attributes = context.obtainStyledAttributes(attrs, R.styleable.Indicating)
        try {
            indicatorHeight = attributes.getDimensionPixelOffset(R.styleable.Indicating_indicatorHeight, 1)
            paint.color = attributes.getColor(R.styleable.Indicating_indicatorColor, Color.BLACK)
            paint.style = Paint.Style.FILL
        } finally {
            attributes.recycle()
        }
    }

    override fun draw(canvas: Canvas) {
        super.draw(canvas)
        val restoreCount = canvas.save()
        canvas.translate(scrollX.toFloat(), scrollY.toFloat())
        if (canScrollVertically(-1)) {
            temp.set(0, 0, width, indicatorHeight)
            canvas.drawRect(temp, paint)
        }
        if (canScrollVertically(1)) {
            temp.set(0, height - indicatorHeight, width, height)
            canvas.drawRect(temp, paint)
        }
        canvas.restoreToCount(restoreCount)
    }
}
