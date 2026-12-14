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

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.hippo.ehviewer.R
import com.hippo.ehviewer.Settings
import com.hippo.yorozuya.ViewUtils
import rikka.core.res.resolveColor

class GalleryGuideView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : ViewGroup(context, attrs, defStyleAttr), View.OnClickListener {
    private val points = FloatArray(3 * 4)
    private val bgColor = context.theme.resolveColor(R.attr.guideBackgroundColor)
    private val paint = Paint().apply {
        color = context.theme.resolveColor(R.attr.guideTitleColor)
        style = Paint.Style.STROKE
        strokeWidth = context.resources.getDimension(R.dimen.gallery_guide_divider_width)
    }
    private var step = 0
    private var leftText: TextView? = null
    private var rightText: TextView? = null
    private var menuText: TextView? = null
    private var progressText: TextView? = null
    private var longClickText: TextView? = null

    init {
        setOnClickListener(this)
        setWillNotDraw(false)
        bind()
    }

    private fun bind() {
        removeAllViews()
        leftText = null
        rightText = null
        menuText = null
        progressText = null
        longClickText = null
        val inflater = LayoutInflater.from(context)
        if (step == 0) {
            inflater.inflate(R.layout.widget_gallery_guide_1, this)
            leftText = getChildAt(0) as TextView
            rightText = getChildAt(1) as TextView
            menuText = getChildAt(2) as TextView
            progressText = getChildAt(3) as TextView
        } else {
            inflater.inflate(R.layout.widget_gallery_guide_2, this)
            longClickText = getChildAt(0) as TextView
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        check(MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY && MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY)
        if (step == 0) {
            val third = MeasureSpec.makeMeasureSpec(width / 3, MeasureSpec.EXACTLY)
            val fullHeight = MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY)
            val halfHeight = MeasureSpec.makeMeasureSpec(height / 2, MeasureSpec.EXACTLY)
            leftText!!.measure(third, fullHeight)
            rightText!!.measure(third, fullHeight)
            menuText!!.measure(third, halfHeight)
            progressText!!.measure(third, halfHeight)
        } else {
            longClickText!!.measure(
                MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
            )
        }
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val width = r - l
        val height = b - t
        if (step == 0) {
            leftText!!.layout(0, 0, width / 3, height)
            rightText!!.layout(width * 2 / 3, 0, width, height)
            menuText!!.layout(width / 3, 0, width * 2 / 3, height / 2)
            progressText!!.layout(width / 3, height / 2, width * 2 / 3, height)
        } else {
            longClickText!!.layout(0, 0, width, height)
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (step == 0) {
            points[0] = w.toFloat() / 3
            points[1] = 0f
            points[2] = w.toFloat() / 3
            points[3] = h.toFloat()
            points[4] = (w * 2).toFloat() / 3
            points[5] = 0f
            points[6] = (w * 2).toFloat() / 3
            points[7] = h.toFloat()
            points[8] = w.toFloat() / 3
            points[9] = h.toFloat() / 2
            points[10] = (w * 2).toFloat() / 3
            points[11] = h.toFloat() / 2
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(bgColor)
        if (step == 0) canvas.drawLines(points, paint)
    }

    override fun onClick(v: View) {
        if (step == 0) {
            step++
            bind()
        } else {
            Settings.putGuideGallery(false)
            ViewUtils.removeFromParent(this)
        }
    }
}
