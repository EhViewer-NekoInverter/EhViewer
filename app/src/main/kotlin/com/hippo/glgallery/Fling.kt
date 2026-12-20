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

import android.content.Context
import android.hardware.SensorManager
import android.view.ViewConfiguration
import android.view.animation.Interpolator
import com.hippo.glview.anim.Animation
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln

internal abstract class Fling(context: Context) : Animation() {
    private val physicalCoeff = SensorManager.GRAVITY_EARTH * 39.37f *
        (context.resources.displayMetrics.density * 160f) * 0.84f

    init {
        interpolator = FLING_INTERPOLATOR
    }

    private fun getSplineDeceleration(velocity: Int): Double = ln((INFLEXION * abs(velocity) / (FLING_FRICTION * physicalCoeff)).toDouble())

    protected open fun getSplineFlingDuration(velocity: Int): Int {
        val deceleration = getSplineDeceleration(velocity)
        val decelMinusOne = DECELERATION_RATE - 1.0
        return (1000.0 * exp(deceleration / decelMinusOne)).toInt()
    }

    protected open fun getSplineFlingDistance(velocity: Int): Double {
        val deceleration = getSplineDeceleration(velocity)
        val decelMinusOne = DECELERATION_RATE - 1.0
        return FLING_FRICTION * physicalCoeff * exp(DECELERATION_RATE / decelMinusOne * deceleration)
    }

    protected open fun adjustDuration(oldFinal: Int, newFinal: Int, duration: Int): Int {
        val x = abs(newFinal.toFloat() / oldFinal)
        val index = (NB_SAMPLES * x).toInt()
        if (index < NB_SAMPLES) {
            val xInf = index.toFloat() / NB_SAMPLES
            val xSup = (index + 1).toFloat() / NB_SAMPLES
            val tInf = SPLINE_TIME[index]
            val tSup = SPLINE_TIME[index + 1]
            val timeCoef = tInf + (x - xInf) / (xSup - xInf) * (tSup - tInf)
            // Preserve the original integer conversion before multiplication.
            return duration * timeCoef.toInt()
        }
        return duration
    }

    companion object {
        private val DECELERATION_RATE = (ln(0.78) / ln(0.9)).toFloat()
        private const val INFLEXION = 0.35f
        private const val START_TENSION = 0.5f
        private const val END_TENSION = 1.0f
        private const val P1 = START_TENSION * INFLEXION
        private const val P2 = 1.0f - END_TENSION * (1.0f - INFLEXION)
        private val FLING_FRICTION = ViewConfiguration.getScrollFriction()
        private const val NB_SAMPLES = 100
        private val SPLINE_POSITION = FloatArray(NB_SAMPLES + 1)
        private val FLING_INTERPOLATOR = Interpolator { input ->
            val index = (NB_SAMPLES * input).toInt()
            var distanceCoef = 1f
            if (index < NB_SAMPLES) {
                val tInf = index.toFloat() / NB_SAMPLES
                val tSup = (index + 1).toFloat() / NB_SAMPLES
                val dInf = SPLINE_POSITION[index]
                val dSup = SPLINE_POSITION[index + 1]
                val velocityCoef = (dSup - dInf) / (tSup - tInf)
                distanceCoef = dInf + (input - tInf) * velocityCoef
            }
            distanceCoef
        }
        private val SPLINE_TIME = FloatArray(NB_SAMPLES + 1)

        init {
            var xMin = 0f
            var yMin = 0f
            for (i in 0 until NB_SAMPLES) {
                val alpha = i.toFloat() / NB_SAMPLES
                var xMax = 1f
                var x: Float
                var coefficient: Float
                while (true) {
                    x = xMin + (xMax - xMin) / 2f
                    coefficient = 3f * x * (1f - x)
                    val tx = coefficient * ((1f - x) * P1 + x * P2) + x * x * x
                    if (abs(tx - alpha) < 1E-5) break
                    if (tx > alpha) xMax = x else xMin = x
                }
                SPLINE_POSITION[i] = coefficient * ((1f - x) * START_TENSION + x) + x * x * x

                var yMax = 1f
                var y: Float
                while (true) {
                    y = yMin + (yMax - yMin) / 2f
                    coefficient = 3f * y * (1f - y)
                    val dy = coefficient * ((1f - y) * START_TENSION + y) + y * y * y
                    if (abs(dy - alpha) < 1E-5) break
                    if (dy > alpha) yMax = y else yMin = y
                }
                SPLINE_TIME[i] = coefficient * ((1f - y) * P1 + y * P2) + y * y * y
            }
            SPLINE_POSITION[NB_SAMPLES] = 1f
            SPLINE_TIME[NB_SAMPLES] = 1f
        }
    }
}
