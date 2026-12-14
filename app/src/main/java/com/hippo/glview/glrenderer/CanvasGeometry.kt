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

import com.hippo.yorozuya.MathUtils

internal object CanvasGeometry {
    @JvmStatic
    fun createBoxCoordinates(circleVertexCount: Int, circleOffset: Int, lastOffset: Int): FloatArray {
        val coordinates = FloatArray(lastOffset * 2)
        val initial = floatArrayOf(
            0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f,
            0f, 0f, 1f, 1f,
            0f, 0f, 0f, 1f, 1f, 1f, 1f, 0f,
            0.5f, 0.5f,
        )
        System.arraycopy(initial, 0, coordinates, 0, initial.size)
        val offset = circleOffset * 2
        val n = circleVertexCount / 4
        for (i in 0..n) {
            val value = Math.sin(MathUtils.radians(90f / n * i).toDouble()).toFloat() / 2
            val positive = value + 0.5f
            val negative = -value + 0.5f
            coordinates[offset + i * 2 + 1] = positive
            coordinates[offset + n * 2 - i * 2] = positive
            coordinates[offset + n * 2 + i * 2] = negative
            coordinates[offset + n * 4 - i * 2 + 1] = positive
            coordinates[offset + n * 4 + i * 2 + 1] = negative
            coordinates[offset + n * 6 - i * 2] = negative
            coordinates[offset + n * 6 + i * 2] = positive
            coordinates[offset + n * 8 - i * 2 + 1] = negative
        }
        return coordinates
    }
}
