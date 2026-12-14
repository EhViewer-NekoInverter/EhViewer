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
import android.widget.RatingBar
import androidx.appcompat.widget.AppCompatRatingBar

open class GalleryRatingBar : AppCompatRatingBar, RatingBar.OnRatingBarChangeListener {
    private var listener: OnUserRateListener? = null

    constructor(context: Context) : super(context) {
        setOnRatingBarChangeListener(this)
    }

    constructor(context: Context, attrs: AttributeSet?) : super(context, attrs) {
        setOnRatingBarChangeListener(this)
    }

    constructor(context: Context, attrs: AttributeSet?, defStyle: Int) : super(context, attrs, defStyle) {
        setOnRatingBarChangeListener(this)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        listener?.onUserRate(rating)
    }

    open fun setOnUserRateListener(listener: OnUserRateListener?) {
        this.listener = listener
    }

    override fun onRatingChanged(ratingBar: RatingBar, rating: Float, fromUser: Boolean) {
        if (rating <= 0f) setRating(0.5f)
    }

    fun interface OnUserRateListener {
        fun onUserRate(rating: Float)
    }
}
