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
import com.hippo.yorozuya.SimpleHandler

open class TouchHelper(private val owner: TouchOwner) {
    private var prePressed = false
    private var hasPerformedLongPress = false
    private var pendingLongPress: Runnable? = null
    private var pendingTap: CheckForTap? = null
    private var performClick: Runnable? = null
    private var unsetPressedState: Runnable? = null

    open fun onTouch(event: MotionEvent): Boolean {
        val x = event.x
        val y = event.y
        if (event.action == MotionEvent.ACTION_DOWN || event.action == MotionEvent.ACTION_MOVE) {
            owner.setHotspot(x, y)
        }
        if (!owner.isEnabled()) {
            if (event.action == MotionEvent.ACTION_UP && owner.isPressed()) owner.setPressed(false)
            return owner.isClickable() || owner.isLongClickable()
        }
        if (!owner.isClickable() && !owner.isLongClickable()) return false

        when (event.action) {
            MotionEvent.ACTION_UP -> if (owner.isPressed() || prePressed) {
                if (prePressed) setPressed(true, x, y)
                if (!hasPerformedLongPress) {
                    removeLongPressCallback()
                    val click = performClick ?: Runnable { owner.performClick() }.also { performClick = it }
                    if (!SimpleHandler.getInstance().post(click)) owner.performClick()
                }
                val unset = unsetPressedState ?: Runnable { owner.setPressed(false) }.also { unsetPressedState = it }
                if (prePressed) {
                    SimpleHandler.getInstance().postDelayed(unset, ViewConfiguration.getPressedStateDuration().toLong())
                } else if (!SimpleHandler.getInstance().post(unset)) {
                    unset.run()
                }
                removeTapCallback()
            }
            MotionEvent.ACTION_DOWN -> {
                hasPerformedLongPress = false
                prePressed = true
                val tap = pendingTap ?: CheckForTap().also { pendingTap = it }
                tap.x = event.x
                tap.y = event.y
                SimpleHandler.getInstance().postDelayed(tap, ViewConfiguration.getTapTimeout().toLong())
            }
            MotionEvent.ACTION_CANCEL -> {
                owner.setPressed(false)
                removeTapCallback()
                removeLongPressCallback()
            }
            MotionEvent.ACTION_MOVE -> {
                owner.setHotspot(x, y)
                if (!pointInView(x, y, touchSlop.toFloat())) {
                    removeTapCallback()
                    if (owner.isPressed()) {
                        removeLongPressCallback()
                        owner.setPressed(false)
                    }
                }
            }
        }
        return true
    }

    private fun setPressed(pressed: Boolean, x: Float, y: Float) {
        owner.setPressed(pressed)
        if (pressed) owner.setHotspot(x, y)
    }

    open fun pointInView(localX: Float, localY: Float, slop: Float): Boolean = localX >= -slop && localY >= -slop &&
        localX < owner.getWidth() + slop && localY < owner.getHeight() + slop

    private fun removeLongPressCallback() {
        pendingLongPress?.let { SimpleHandler.getInstance().removeCallbacks(it) }
    }

    private fun removeTapCallback() {
        pendingTap?.let {
            prePressed = false
            SimpleHandler.getInstance().removeCallbacks(it)
        }
    }

    private fun checkForLongClick(delayOffset: Int) {
        if (owner.isLongClickable()) {
            hasPerformedLongPress = false
            val check = pendingLongPress ?: Runnable {
                if (owner.isPressed() && owner.performLongClick()) hasPerformedLongPress = true
            }.also { pendingLongPress = it }
            SimpleHandler.getInstance().postDelayed(check, (ViewConfiguration.getLongPressTimeout() - delayOffset).toLong())
        }
    }

    private inner class CheckForTap : Runnable {
        var x = 0f
        var y = 0f

        override fun run() {
            prePressed = false
            setPressed(true, x, y)
            checkForLongClick(ViewConfiguration.getTapTimeout())
        }
    }

    companion object {
        private var touchSlop = 8

        @JvmStatic
        fun initialize(context: Context) {
            touchSlop = LayoutUtils.dp2pix(context, 8f)
        }
    }
}
