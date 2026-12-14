/*
 * Copyright (C) 2010 The Android Open Source Project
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

package com.hippo.glview.glrenderer

open class GLPaint {
    private var lineWidth = 1f
    private var color = 0
    private var backgroundColor = 0

    open fun getColor(): Int = color

    open fun setColor(color: Int) {
        this.color = color
    }

    open fun getBackgroundColor(): Int = backgroundColor

    open fun setBackgroundColor(backgroundColor: Int) {
        this.backgroundColor = backgroundColor
    }

    open fun getLineWidth(): Float = lineWidth

    open fun setLineWidth(width: Float) {
        if (width < 0) throw IllegalArgumentException("width < 0")
        lineWidth = width
    }
}
