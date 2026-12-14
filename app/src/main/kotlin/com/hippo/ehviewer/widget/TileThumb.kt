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
import android.util.AttributeSet
import com.hippo.widget.LoadImageView
import com.hippo.yorozuya.MathUtils

open class TileThumb : LoadImageView {
    constructor(context: Context) : super(context)
    constructor(context: Context, attrs: AttributeSet?) : super(context, attrs)
    constructor(context: Context, attrs: AttributeSet?, defStyleAttr: Int) : super(context, attrs, defStyleAttr)

    open fun setThumbSize(thumbWidth: Int, thumbHeight: Int) {
        val aspect = if (thumbWidth > 0 && thumbHeight > 0) {
            MathUtils.clamp(thumbWidth.toFloat() / thumbHeight, 0.33f, 1.5f)
        } else {
            0.67f
        }
        this.aspect = aspect
    }
}
