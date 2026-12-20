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

package com.hippo.yorozuya

import kotlin.math.PI
import kotlin.math.hypot

object MathUtils {
    fun dist(x1: Float, y1: Float, x2: Float, y2: Float): Float = hypot(x2 - x1, y2 - y1)

    fun radians(degrees: Float): Float = (degrees / 180f) * PI.toFloat()

    fun lerp(start: Int, stop: Int, amount: Float): Int = start + ((stop - start) * amount).toInt()

    fun lerp(start: Float, stop: Float, amount: Float): Float = start + (stop - start) * amount

    fun delerp(start: Int, stop: Int, value: Int): Float = if (stop == start) 1f else (value - start).toFloat() / (stop - start)

    fun delerp(start: Float, stop: Float, value: Float): Float = if (stop == start) 1f else (value - start) / (stop - start)

    fun clamp(value: Int, min: Int, max: Int): Int = value.coerceIn(min, max)

    fun clamp(value: Float, min: Float, max: Float): Float = value.coerceIn(min, max)

    fun clamp(value: Long, min: Long, max: Long): Long = value.coerceIn(min, max)

    fun nextPowerOf2(value: Int): Int {
        require(value in 1..(1 shl 30)) { "value is invalid: $value" }
        return if (value == 1) 1 else value.dec().takeHighestOneBit() shl 1
    }

    fun hammingWeight(value: Int): Int = value.countOneBits()

    fun ceilDivide(dividend: Int, divisor: Int): Int = (dividend + divisor - 1) / divisor

    fun positiveModulo(value: Float, modulus: Float): Float = (value % modulus).let { if (it < 0) it + modulus else it }
}
