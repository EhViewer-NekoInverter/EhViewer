/*
 * Copyright 2015 Hippo Seven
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

package com.hippo.glview.view

import android.content.Context
import android.view.MotionEvent
import android.view.ViewConfiguration
import com.hippo.yorozuya.LayoutUtils
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

open class TouchHelper(private val owner: TouchOwner) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var prePressed = false
    private var hasPerformedLongPress = false
    private var longPressJob: Job? = null
    private var tapJob: Job? = null

    open fun onTouch(event: MotionEvent): Boolean {
        val x = event.x
        val y = event.y
        if (!owner.isEnabled) {
            if (event.action == MotionEvent.ACTION_UP && owner.isPressed) owner.isPressed = false
            return owner.isClickable || owner.isLongClickable
        }
        if (!owner.isClickable && !owner.isLongClickable) return false

        when (event.action) {
            MotionEvent.ACTION_UP -> if (owner.isPressed || prePressed) {
                if (prePressed) owner.isPressed = true
                if (!hasPerformedLongPress) {
                    removeLongPressCallback()
                    scope.launch { owner.performClick() }
                }
                if (prePressed) {
                    scope.launch {
                        delay(ViewConfiguration.getPressedStateDuration().toLong().milliseconds)
                        owner.isPressed = false
                    }
                } else {
                    scope.launch { owner.isPressed = false }
                }
                removeTapCallback()
            }
            MotionEvent.ACTION_DOWN -> {
                hasPerformedLongPress = false
                prePressed = true
                tapJob?.cancel()
                tapJob = scope.launch {
                    delay(ViewConfiguration.getTapTimeout().toLong().milliseconds)
                    prePressed = false
                    owner.isPressed = true
                    checkForLongClick(ViewConfiguration.getTapTimeout())
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                owner.isPressed = false
                removeTapCallback()
                removeLongPressCallback()
            }
            MotionEvent.ACTION_MOVE -> {
                if (!pointInView(x, y, touchSlop.toFloat())) {
                    removeTapCallback()
                    if (owner.isPressed) {
                        removeLongPressCallback()
                        owner.isPressed = false
                    }
                }
            }
        }
        return true
    }

    open fun pointInView(localX: Float, localY: Float, slop: Float): Boolean = localX >= -slop && localY >= -slop &&
        localX < owner.width + slop && localY < owner.height + slop

    private fun removeLongPressCallback() {
        longPressJob?.cancel()
        longPressJob = null
    }

    private fun removeTapCallback() {
        if (tapJob != null) {
            prePressed = false
            tapJob?.cancel()
            tapJob = null
        }
    }

    private fun checkForLongClick(delayOffset: Int) {
        if (owner.isLongClickable) {
            hasPerformedLongPress = false
            longPressJob?.cancel()
            longPressJob = scope.launch {
                delay((ViewConfiguration.getLongPressTimeout() - delayOffset).toLong().milliseconds)
                if (owner.isPressed && owner.performLongClick()) hasPerformedLongPress = true
            }
        }
    }

    companion object {
        private var touchSlop = 8

        fun initialize(context: Context) {
            touchSlop = LayoutUtils.dpToPx(context, 8f)
        }
    }
}
