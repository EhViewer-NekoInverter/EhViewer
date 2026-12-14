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
package com.hippo.drawable

import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import androidx.core.graphics.withClip

/**
 * Show a part of the original drawable
 */
class PreciselyClipDrawable(
    drawable: Drawable,
    offsetX: Int,
    offsetY: Int,
    width: Int,
    height: Int,
) : DrawableWrapper(drawable) {
    private val scale: RectF
    private val tempBounds = Rect()

    init {
        val originWidth = drawable.intrinsicWidth.toFloat()
        val originHeight = drawable.intrinsicHeight.toFloat()
        scale = RectF(
            (offsetX / originWidth).coerceIn(0.0f, 1.0f),
            (offsetY / originHeight).coerceIn(0.0f, 1.0f),
            ((offsetX + width) / originWidth).coerceIn(0.0f, 1.0f),
            ((offsetY + height) / originHeight).coerceIn(0.0f, 1.0f),
        )
    }

    override fun onBoundsChange(bounds: Rect) {
        tempBounds.left = ((scale.left * bounds.right - scale.right * bounds.left) / (scale.left * (1 - scale.right) - scale.right * (1 - scale.left))).toInt()
        tempBounds.right = (((1 - scale.right) * bounds.left - (1 - scale.left) * bounds.right) / (scale.left * (1 - scale.right) - scale.right * (1 - scale.left))).toInt()
        tempBounds.top = ((scale.top * bounds.bottom - scale.bottom * bounds.top) / (scale.top * (1 - scale.bottom) - scale.bottom * (1 - scale.top))).toInt()
        tempBounds.bottom = (((1 - scale.bottom) * bounds.top - (1 - scale.top) * bounds.bottom) / (scale.top * (1 - scale.bottom) - scale.bottom * (1 - scale.top))).toInt()
        super.onBoundsChange(tempBounds)
    }

    override fun getIntrinsicWidth(): Int = (super.intrinsicWidth * scale.width()).toInt()

    override fun getIntrinsicHeight(): Int = (super.intrinsicHeight * scale.height()).toInt()

    override fun draw(canvas: Canvas) {
        canvas.withClip(bounds) { super.draw(canvas) }
    }
}
