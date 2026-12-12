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

import kotlin.math.max
import kotlin.math.min

/** Pure geometry for the two image views sharing a pager viewport. */
internal object DoublePageGeometry {
    const val SCALE = 8
    private const val SCALE_MIN = 0.1f
    private const val SCALE_MAX = 10.0f

    @JvmStatic
    fun layout(
        out: FloatArray,
        viewportWidth: Int,
        viewportHeight: Int,
        primaryWidth: Int,
        primaryHeight: Int,
        secondaryWidth: Int,
        secondaryHeight: Int,
        rtl: Boolean,
        scaleMode: Int,
        startPosition: Int,
        fixedScale: Float,
        pageInterval: Int,
    ) {
        out.fill(0f)
        val hasPrimary = primaryWidth > 0 && primaryHeight > 0
        val hasSecondary = secondaryWidth > 0 && secondaryHeight > 0
        if (viewportWidth <= 0 || viewportHeight <= 0 || (!hasPrimary && !hasSecondary)) return

        val nativeHeight = (if (hasPrimary) primaryHeight else secondaryHeight).toFloat()
        val firstWidth = if (hasPrimary) primaryWidth.toFloat() else 0f
        val secondWidth = if (hasSecondary) secondaryWidth * nativeHeight / secondaryHeight else 0f
        val nativeWidth = firstWidth + secondWidth
        val gap = if (hasPrimary && hasSecondary) min(max(0, pageInterval), viewportWidth).toFloat() else 0f
        val fitWidth = (viewportWidth - gap) / nativeWidth
        val fitHeight = viewportHeight / nativeHeight
        val scale = max(
            SCALE_MIN,
            min(
                SCALE_MAX,
                when (scaleMode) {
                    ImageView.SCALE_ORIGIN -> 1.0f
                    ImageView.SCALE_FIT_WIDTH -> fitWidth
                    ImageView.SCALE_FIT_HEIGHT -> fitHeight
                    ImageView.SCALE_FIT -> min(fitWidth, fitHeight)
                    else -> fixedScale
                },
            ),
        )
        val w1 = firstWidth * scale
        val w2 = secondWidth * scale
        val height = nativeHeight * scale
        val width = w1 + w2 + gap
        val right = startPosition == ImageView.START_POSITION_TOP_RIGHT ||
            startPosition == ImageView.START_POSITION_BOTTOM_RIGHT
        val bottom = startPosition == ImageView.START_POSITION_BOTTOM_LEFT ||
            startPosition == ImageView.START_POSITION_BOTTOM_RIGHT
        val center = startPosition == ImageView.START_POSITION_CENTER
        val x = initialPosition(viewportWidth.toFloat(), width, right, center)
        val y = initialPosition(viewportHeight.toFloat(), height, bottom, center)

        if (hasPrimary) {
            val left = if (rtl && hasSecondary) x + w2 + gap else x
            out[0] = left
            out[1] = y
            out[2] = left + w1
            out[3] = y + height
        }
        if (hasSecondary) {
            val left = if (!rtl && hasPrimary) x + w1 + gap else x
            out[4] = left
            out[5] = y
            out[6] = left + w2
            out[7] = y + height
        }
        out[SCALE] = scale
    }

    private fun initialPosition(viewport: Float, content: Float, end: Boolean, center: Boolean): Float {
        if (content <= viewport || center) return (viewport - content) / 2
        return if (end) viewport - content else 0f
    }

    @JvmStatic
    fun correction(start: Float, end: Float, viewport: Float): Float {
        val size = end - start
        if (size <= viewport) return (viewport - size) / 2 - start
        if (start > 0) return -start
        if (end < viewport) return viewport - end
        return 0f
    }

    @JvmStatic
    fun hasScrollableBounds(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        viewportWidth: Int,
        viewportHeight: Int,
    ): Boolean = right - left > viewportWidth || bottom - top > viewportHeight
}
