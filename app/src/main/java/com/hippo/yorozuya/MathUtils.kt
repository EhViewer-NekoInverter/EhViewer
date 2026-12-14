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

import java.util.Random

object MathUtils {
    private val random = Random()
    private const val DEG_TO_RAD = 3.1415926f / 180.0f
    private const val RAD_TO_DEG = 180.0f / 3.1415926f

    @JvmStatic
    fun abs(v: Float): Float = if (v > 0) v else -v

    @JvmStatic
    fun log(a: Float): Float = Math.log(a.toDouble()).toFloat()

    @JvmStatic
    fun exp(a: Float): Float = Math.exp(a.toDouble()).toFloat()

    @JvmStatic
    fun pow(a: Float, b: Float): Float = Math.pow(a.toDouble(), b.toDouble()).toFloat()

    @JvmStatic
    fun max(a: Float, b: Float): Float = Math.max(a, b)

    @JvmStatic
    fun max(a: Int, b: Int): Float = Math.max(a, b).toFloat()

    @JvmStatic
    fun max(a: Float, b: Float, c: Float): Float = if (a > b) Math.max(a, c) else Math.max(b, c)

    @JvmStatic
    fun max(a: Int, b: Int, c: Int): Float = (if (a > b) Math.max(a, c) else Math.max(b, c)).toFloat()

    @JvmStatic
    fun max(vararg values: Float): Float {
        require(values.isNotEmpty()) { "Empty argument" }
        var result = values[0]
        for (i in 1 until values.size) if (values[i] > result) result = values[i]
        return result
    }

    @JvmStatic
    fun max(vararg values: Int): Int {
        require(values.isNotEmpty()) { "Empty argument" }
        var result = values[0]
        for (i in 1 until values.size) if (values[i] > result) result = values[i]
        return result
    }

    @JvmStatic
    fun min(a: Float, b: Float): Float = Math.min(a, b)

    @JvmStatic
    fun min(a: Int, b: Int): Float = Math.min(a, b).toFloat()

    @JvmStatic
    fun min(a: Float, b: Float, c: Float): Float = if (a < b) Math.min(a, c) else Math.min(b, c)

    @JvmStatic
    fun min(a: Int, b: Int, c: Int): Float = (if (a < b) Math.min(a, c) else Math.min(b, c)).toFloat()

    @JvmStatic
    fun min(vararg values: Float): Float {
        require(values.isNotEmpty()) { "Empty argument" }
        var result = values[0]
        for (i in 1 until values.size) if (values[i] < result) result = values[i]
        return result
    }

    @JvmStatic
    fun min(vararg values: Int): Int {
        require(values.isNotEmpty()) { "Empty argument" }
        var result = values[0]
        for (i in 1 until values.size) if (values[i] < result) result = values[i]
        return result
    }

    @JvmStatic
    fun dist(x1: Float, y1: Float, x2: Float, y2: Float): Float = Math.hypot((x2 - x1).toDouble(), (y2 - y1).toDouble()).toFloat()

    @JvmStatic
    fun dist(x1: Float, y1: Float, z1: Float, x2: Float, y2: Float, z2: Float): Float {
        val x = x2 - x1
        val y = y2 - y1
        val z = z2 - z1
        return Math.sqrt((x * x + y * y + z * z).toDouble()).toFloat()
    }

    @JvmStatic
    fun near(x1: Float, y1: Float, x2: Float, y2: Float, slop: Float): Boolean = dist(x1, y1, x2, y2) < slop

    @JvmStatic
    fun near(x1: Float, y1: Float, z1: Float, x2: Float, y2: Float, z2: Float, slop: Float): Boolean = dist(x1, y1, z1, x2, y2, z2) < slop

    @JvmStatic
    fun mag(a: Float, b: Float): Float = Math.hypot(a.toDouble(), b.toDouble()).toFloat()

    @JvmStatic
    fun mag(a: Float, b: Float, c: Float): Float = Math.sqrt((a * a + b * b + c * c).toDouble()).toFloat()

    @JvmStatic
    fun sq(v: Float): Float = v * v

    @JvmStatic
    fun cross(v1x: Float, v1y: Float, v2x: Float, v2y: Float): Float = v1x * v2y - v1y * v2x

    @JvmStatic
    fun radians(degrees: Float): Float = degrees * DEG_TO_RAD

    @JvmStatic
    fun degrees(radians: Float): Float = radians * RAD_TO_DEG

    @JvmStatic
    fun acos(value: Float): Float = Math.acos(value.toDouble()).toFloat()

    @JvmStatic
    fun asin(value: Float): Float = Math.asin(value.toDouble()).toFloat()

    @JvmStatic
    fun atan(value: Float): Float = Math.atan(value.toDouble()).toFloat()

    @JvmStatic
    fun atan2(a: Float, b: Float): Float = Math.atan2(a.toDouble(), b.toDouble()).toFloat()

    @JvmStatic
    fun tan(angle: Float): Float = Math.tan(angle.toDouble()).toFloat()

    @JvmStatic
    fun lerp(start: Int, stop: Int, amount: Float): Int = start + ((stop - start) * amount).toInt()

    @JvmStatic
    fun lerp(start: Float, stop: Float, amount: Float): Float = start + (stop - start) * amount

    @JvmStatic
    fun delerp(start: Int, stop: Int, value: Int): Float = if (stop == start) 1f else (value - start).toFloat() / (stop - start).toFloat()

    @JvmStatic
    fun delerp(start: Float, stop: Float, value: Float): Float = if (stop == start) 1f else (value - start) / (stop - start)

    @JvmStatic
    fun norm(start: Float, stop: Float, value: Float): Float = (value - start) / (stop - start)

    @JvmStatic
    fun map(minStart: Float, minStop: Float, maxStart: Float, maxStop: Float, value: Float): Float = maxStart + (maxStart - maxStop) * ((value - minStart) / (minStop - minStart))

    @JvmStatic
    fun clamp(x: Int, min: Int, max: Int): Int = if (x > max) max else Math.max(x, min)

    @JvmStatic
    fun clamp(x: Float, min: Float, max: Float): Float = if (x > max) max else Math.max(x, min)

    @JvmStatic
    fun clamp(x: Long, min: Long, max: Long): Long = if (x > max) max else Math.max(x, min)

    @JvmStatic
    fun nextPowerOf2(n: Int): Int {
        require(n > 0 && n <= (1 shl 30)) { "n is invalid: $n" }
        return if (n == 1) 1 else Integer.highestOneBit(n - 1) shl 1
    }

    @JvmStatic
    fun previousPowerOf2(n: Int): Int {
        require(n > 0 && n <= (1 shl 30)) { "n is invalid: $n" }
        return Integer.highestOneBit(n)
    }

    @JvmStatic
    fun hammingWeight(n: Int): Int = Integer.bitCount(n)

    @JvmStatic
    fun ceilDivide(a: Int, b: Int): Int = (a + b - 1) / b

    @JvmStatic
    fun ceilDivide(a: Long, b: Long): Long = (a + b - 1) / b

    @JvmStatic
    fun coverageRadius(w: Float, h: Float, x: Float, y: Float): Float = dist(x, y, if (x > w / 2) 0f else w, if (y > h / 2) 0f else h)

    @JvmStatic
    fun positiveModulo(x: Float, y: Float): Float {
        var result = x % y
        if (x < 0) result += y
        return result
    }

    @JvmStatic
    fun negativeModulo(x: Float, y: Float): Float {
        var result = x % y
        if (x > 0) result -= y
        return result
    }

    @JvmStatic
    fun random(howbig: Int): Int = (random.nextFloat() * howbig).toInt()

    @JvmStatic
    fun random(howsmall: Int, howbig: Int): Int = if (howsmall >= howbig) howsmall else lerp(howsmall, howbig, random.nextFloat())

    @JvmStatic
    fun random(howbig: Float): Float = random.nextFloat() * howbig

    @JvmStatic
    fun random(howsmall: Float, howbig: Float): Float = if (howsmall >= howbig) howsmall else lerp(howsmall, howbig, random.nextFloat())

    @JvmStatic
    fun randomSeed(seed: Long) = random.setSeed(seed)
}
