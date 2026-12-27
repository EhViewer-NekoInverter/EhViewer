/*
 * Copyright 2014-2016 Hippo Seven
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
import androidx.appcompat.R
import androidx.appcompat.widget.AppCompatRatingBar

class GalleryRatingBar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = R.attr.ratingBarStyle,
) : AppCompatRatingBar(context, attrs, defStyleAttr) {
    var onUserRateListener: OnUserRateListener? = null

    init {
        setOnRatingBarChangeListener { _, value, _ -> if (value <= 0f) rating = 0.5f }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        onUserRateListener?.onUserRate(rating)
    }

    fun interface OnUserRateListener {
        fun onUserRate(rating: Float)
    }
}
