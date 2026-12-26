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

package com.hippo.glview.anim

import android.view.animation.Interpolator
import com.hippo.yorozuya.MathUtils

/**
 * Calculates animation progress from timestamps supplied to [calculate].
 * After [start] or [reset], the first timestamp establishes the start time.
 * [onCalculate] may cancel the animation; an interpolator may produce values outside 0..1.
 */
abstract class Animation {
    private var startTime = NO_ANIMATION
    var duration = 0L
    var interpolator: Interpolator? = null
    var repeatCount = 0
    private var runCount = 0

    val isRunning: Boolean
        get() = startTime > 0 || startTime == ANIMATION_START

    fun start() {
        if (startTime == NO_ANIMATION) {
            startTime = ANIMATION_START
            runCount = 0
        }
    }

    fun setStartTime(time: Long) {
        startTime = time
    }

    fun cancel() {
        startTime = NO_ANIMATION
    }

    fun reset() {
        startTime = ANIMATION_START
        runCount = 0
    }

    fun calculate(currentTimeMillis: Long): Boolean {
        if (startTime == NO_ANIMATION) return false
        if (startTime == ANIMATION_START) startTime = currentTimeMillis

        val elapsed = currentTimeMillis - startTime
        val progress = MathUtils.clamp(
            if (duration == 0L) 1f else elapsed.toFloat() / duration,
            0f,
            1f,
        )
        val currentInterpolator = interpolator
        onCalculate(currentInterpolator?.getInterpolation(progress) ?: progress)

        // onCalculate may cancel the animation.
        if (startTime != NO_ANIMATION && elapsed >= duration) {
            runCount++
            if (runCount >= repeatCount && repeatCount != INFINITE) {
                onFinish()
                startTime = NO_ANIMATION
            } else {
                startTime += elapsed
            }
        }
        return startTime != NO_ANIMATION
    }

    protected abstract fun onCalculate(progress: Float)

    protected open fun onFinish() {}

    companion object {
        const val INFINITE = -1
        private const val ANIMATION_START = -1L
        private const val NO_ANIMATION = -2L
    }
}
