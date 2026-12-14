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

package com.hippo.glgallery

import android.view.MotionEvent

internal class DownUpDetector(private val listener: DownUpListener) {
    private var stillDown = false

    private fun setState(down: Boolean, event: MotionEvent) {
        if (down == stillDown) return
        stillDown = down
        if (down) listener.onDown(event) else listener.onUp(event)
    }

    fun onTouchEvent(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> setState(true, event)
            MotionEvent.ACTION_POINTER_DOWN -> listener.onPointerDown(event)
            MotionEvent.ACTION_UP -> {
                listener.onPointerUp(event)
                setState(false, event)
            }
            MotionEvent.ACTION_CANCEL -> setState(false, event)
        }
    }

    fun isDown(): Boolean = stillDown

    interface DownUpListener {
        fun onDown(event: MotionEvent)
        fun onUp(event: MotionEvent)
        fun onPointerDown(event: MotionEvent)
        fun onPointerUp(event: MotionEvent)
    }
}
