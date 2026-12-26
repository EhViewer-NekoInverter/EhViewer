/*
 * Copyright 2026 Moedog
 *
 * This file is part of EhViewer
 *
 * EhViewer is free software: you can redistribute it and/or
 * modify it under the terms of the GNU General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * EhViewer is distributed in the hope that it will be useful, but
 * WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY
 * or FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with EhViewer.
 * If not, see <https://www.gnu.org/licenses/>.
 */
package com.hippo.glgallery

import kotlin.math.max
import kotlin.math.min

/** Pure geometry for the two image views sharing a pager viewport. */
internal object DoublePageGeometry {
    const val SCALE = 8
    private const val SCALE_MIN = 0.1f
    private const val SCALE_MAX = 10.0f

    fun layout(
        out: FloatArray,
        viewportWidth: Int,
        viewportHeight: Int,
        primaryWidth: Int,
        primaryHeight: Int,
        secondaryWidth: Int,
        secondaryHeight: Int,
        rtl: Boolean,
        scaleMode: ScaleMode,
        startPosition: StartPosition,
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
                    ScaleMode.ORIGIN -> 1.0f
                    ScaleMode.FIT_WIDTH -> fitWidth
                    ScaleMode.FIT_HEIGHT -> fitHeight
                    ScaleMode.FIT -> min(fitWidth, fitHeight)
                    ScaleMode.FIXED -> fixedScale
                },
            ),
        )
        val w1 = firstWidth * scale
        val w2 = secondWidth * scale
        val height = nativeHeight * scale
        val width = w1 + w2 + gap
        val right = startPosition == StartPosition.TOP_RIGHT || startPosition == StartPosition.BOTTOM_RIGHT
        val bottom = startPosition == StartPosition.BOTTOM_LEFT || startPosition == StartPosition.BOTTOM_RIGHT
        val center = startPosition == StartPosition.CENTER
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

    fun correction(start: Float, end: Float, viewport: Float): Float {
        val size = end - start
        if (size <= viewport) return (viewport - size) / 2 - start
        if (start > 0) return -start
        if (end < viewport) return viewport - end
        return 0f
    }

    fun hasScrollableBounds(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        viewportWidth: Int,
        viewportHeight: Int,
    ): Boolean = right - left > viewportWidth || bottom - top > viewportHeight
}
