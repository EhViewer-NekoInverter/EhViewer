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

import android.graphics.Rect
import android.graphics.RectF
import com.hippo.glview.anim.AlphaAnimation
import com.hippo.glview.glrenderer.GLCanvas
import com.hippo.glview.image.ImageTexture
import com.hippo.glview.view.GLView
import com.hippo.yorozuya.AnimationUtils
import com.hippo.yorozuya.MathUtils
import java.util.Arrays

internal class ImageView : GLView(), ImageTexture.Callback {
    private val dst = RectF()
    private val srcActual = RectF()
    private val dstActual = RectF()
    private val validRect = Rect()
    private val alphaAnimation = AlphaAnimation(0f, 1f).apply {
        duration = 300L
        interpolator = AnimationUtils.fastSlowInterpolator
    }
    private var imageTexture: ImageTexture? = null
    private var textureWidth = 0
    private var textureHeight = 0
    private var scaleMode = SCALE_FIT
    private var startPosition = START_POSITION_TOP_RIGHT
    private var scaleValue = 1f
    private var scale = 1f
    private var scaleOffsetDirty = true
    private var positionInRootDirty = true
    private var enableCustomPlace = false

    override fun getSuggestedMinimumWidth(): Int = Math.max(super.getSuggestedMinimumWidth(), if (imageTexture == null) 0 else textureWidth)

    override fun getSuggestedMinimumHeight(): Int = Math.max(super.getSuggestedMinimumHeight(), if (imageTexture == null) 0 else textureHeight)

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        if (imageTexture == null) {
            super.onMeasure(widthSpec, heightSpec)
            return
        }
        val ratio = textureWidth.toFloat() / textureHeight
        val widthSize = MeasureSpec.getSize(widthSpec)
        val heightSize = MeasureSpec.getSize(heightSpec)
        val widthMode = MeasureSpec.getMode(widthSpec)
        val heightMode = MeasureSpec.getMode(heightSpec)
        var measuredWidth = -1
        var measuredHeight = -1
        if (widthMode == MeasureSpec.EXACTLY) {
            measuredWidth = widthSize
            measuredHeight = if (heightMode == MeasureSpec.EXACTLY) {
                heightSize
            } else {
                val height = (widthSize / ratio).toInt()
                if (heightMode == MeasureSpec.AT_MOST) Math.min(height, heightSize) else height
            }
        } else if (heightMode == MeasureSpec.EXACTLY) {
            measuredHeight = heightSize
            measuredWidth = (heightSize * ratio).toInt()
            if (widthMode == MeasureSpec.AT_MOST) measuredWidth = Math.min(measuredWidth, widthSize)
        }
        if (measuredWidth == -1 || measuredHeight == -1) {
            super.onMeasure(widthSpec, heightSpec)
        } else {
            setMeasuredSize(measuredWidth, measuredHeight)
        }
    }

    override fun onSizeChanged(newW: Int, newH: Int, oldW: Int, oldH: Int) {
        scaleOffsetDirty = true
        positionInRootDirty = true
    }

    override fun onPositionInRootChanged(x: Int, y: Int, oldX: Int, oldY: Int) {
        positionInRootDirty = true
        imageTexture?.let {
            getValidRect(validRect)
            if (!validRect.isEmpty) it.start() else it.stop()
        }
    }

    fun getScaleDefault(scaleDefault: FloatArray) {
        if (imageTexture == null) return
        scaleDefault[0] = 1f
        scaleDefault[1] = getWidth().toFloat() / textureWidth
        scaleDefault[2] = getHeight().toFloat() / textureHeight
        scaleDefault[3] = Math.max(scaleDefault[1], scaleDefault[2]) * 2
        for (i in 0..3) scaleDefault[i] = MathUtils.clamp(scaleDefault[i], SCALE_MIN, SCALE_MAX)
        Arrays.sort(scaleDefault)
    }

    fun getImageTexture(): ImageTexture? = imageTexture

    fun setImageTexture(texture: ImageTexture?) {
        imageTexture?.let {
            it.textureCallback = null
            it.stop()
        }
        val oldWidth = textureWidth
        val oldHeight = textureHeight
        imageTexture = texture
        if (texture != null) {
            texture.textureCallback = this
            textureWidth = Math.max(texture.getWidth(), 1)
            textureHeight = Math.max(texture.getHeight(), 1)
            getValidRect(validRect)
            if (!validRect.isEmpty) {
                startAnimation(alphaAnimation, true)
                texture.start()
            }
        } else {
            textureWidth = 1
            textureHeight = 1
        }
        scaleOffsetDirty = true
        positionInRootDirty = true
        if (oldWidth != textureWidth || oldHeight != textureHeight) requestLayout()
    }

    fun isLoaded(): Boolean = imageTexture != null

    private fun ensureScaleOffset(): Boolean {
        if (scaleOffsetDirty) setScaleOffset(scaleMode, startPosition, scaleValue)
        return !scaleOffsetDirty
    }

    fun canFling(): Boolean = ensureScaleOffset() &&
        (dst.left < 0f || dst.top < 0f || dst.right > getWidth() || dst.bottom > getHeight())

    fun getMaxDx(): Int = if (ensureScaleOffset()) Math.max(0, -dst.left.toInt()) else 0

    fun getMinDx(): Int = if (ensureScaleOffset()) Math.min(0, getWidth() - dst.right.toInt()) else 0

    fun getMaxDy(): Int = if (ensureScaleOffset()) Math.max(0, -dst.top.toInt()) else 0

    fun getMinDy(): Int = if (ensureScaleOffset()) Math.min(0, getHeight() - dst.bottom.toInt()) else 0

    fun getScale(): Float = scale

    private fun adjustPosition() {
        val screenWidth = getWidth()
        val screenHeight = getHeight()
        val targetWidth = dst.width()
        val targetHeight = dst.height()
        if (targetWidth > screenWidth) {
            var offset = dst.left
            if (offset > 0) {
                dst.left -= offset
                dst.right -= offset
            } else {
                offset = screenWidth - dst.right
                if (offset > 0) {
                    dst.left += offset
                    dst.right += offset
                }
            }
        } else {
            dst.offsetTo((screenWidth - targetWidth) / 2, dst.top)
        }
        if (targetHeight > screenHeight) {
            var offset = dst.top
            if (offset > 0) {
                dst.top -= offset
                dst.bottom -= offset
            } else {
                offset = screenHeight - dst.bottom
                if (offset > 0) {
                    dst.top += offset
                    dst.bottom += offset
                }
            }
        } else {
            dst.offsetTo(dst.left, (screenHeight - targetHeight) / 2)
        }
    }

    fun setScaleOffset(scaleMode: Int, startPosition: Int, scaleValue: Float) {
        this.scaleMode = scaleMode
        this.startPosition = startPosition
        this.scaleValue = scaleValue
        val screenWidth = getWidth()
        val screenHeight = getHeight()
        if (imageTexture == null || screenWidth == 0 || screenHeight == 0) {
            scaleOffsetDirty = true
            return
        }
        if (enableCustomPlace) {
            scaleOffsetDirty = false
            return
        }
        var targetWidth: Float
        var targetHeight: Float
        when (scaleMode) {
            SCALE_ORIGIN -> {
                scale = 1f
                targetWidth = textureWidth.toFloat()
                targetHeight = textureHeight.toFloat()
            }
            SCALE_FIT_WIDTH -> {
                scale = screenWidth.toFloat() / textureWidth
                targetWidth = screenWidth.toFloat()
                targetHeight = textureHeight * scale
            }
            SCALE_FIT_HEIGHT -> {
                scale = screenHeight.toFloat() / textureHeight
                targetWidth = textureWidth * scale
                targetHeight = screenHeight.toFloat()
            }
            SCALE_FIT -> {
                val scaleX = screenWidth.toFloat() / textureWidth
                val scaleY = screenHeight.toFloat() / textureHeight
                if (scaleX < scaleY) {
                    scale = scaleX
                    targetWidth = screenWidth.toFloat()
                    targetHeight = textureHeight * scaleX
                } else {
                    scale = scaleY
                    targetWidth = textureWidth * scaleY
                    targetHeight = screenHeight.toFloat()
                }
            }
            else -> {
                scale = scaleValue
                targetWidth = textureWidth * scaleValue
                targetHeight = textureHeight * scaleValue
            }
        }
        if (scale < SCALE_MIN) {
            scale = SCALE_MIN
            targetWidth = textureWidth * SCALE_MIN
            targetHeight = textureHeight * SCALE_MIN
        } else if (scale > SCALE_MAX) {
            scale = SCALE_MAX
            targetWidth = textureWidth * SCALE_MAX
            targetHeight = textureHeight * SCALE_MAX
        }
        when (startPosition) {
            START_POSITION_TOP_LEFT -> {
                dst.left = 0f
                dst.top = 0f
            }
            START_POSITION_TOP_RIGHT -> {
                dst.left = screenWidth - targetWidth
                dst.top = 0f
            }
            START_POSITION_BOTTOM_LEFT -> {
                dst.left = 0f
                dst.top = screenHeight - targetHeight
            }
            START_POSITION_BOTTOM_RIGHT -> {
                dst.left = screenWidth - targetWidth
                dst.top = screenHeight - targetHeight
            }
            else -> {
                dst.left = (screenWidth - targetWidth) / 2
                dst.top = (screenHeight - targetHeight) / 2
            }
        }
        dst.right = dst.left + targetWidth
        dst.bottom = dst.top + targetHeight
        adjustPosition()
        scaleOffsetDirty = false
        positionInRootDirty = true
    }

    fun scroll(dx: Int, dy: Int, remain: IntArray) {
        if (!ensureScaleOffset()) {
            remain[0] = dx
            remain[1] = dy
            return
        }
        val screenWidth = getWidth()
        val screenHeight = getHeight()
        if (dst.width() > screenWidth) {
            dst.left -= dx
            dst.right -= dx
            var offset = dst.left
            if (offset > 0) {
                dst.left -= offset
                dst.right -= offset
                remain[0] = -offset.toInt()
            } else {
                offset = screenWidth - dst.right
                if (offset > 0) {
                    dst.left += offset
                    dst.right += offset
                    remain[0] = offset.toInt()
                } else {
                    remain[0] = 0
                }
            }
        } else {
            remain[0] = dx
        }
        if (dst.height() > screenHeight) {
            dst.top -= dy
            dst.bottom -= dy
            var offset = dst.top
            if (offset > 0) {
                dst.top -= offset
                dst.bottom -= offset
                remain[1] = -offset.toInt()
            } else {
                offset = screenHeight - dst.bottom
                if (offset > 0) {
                    dst.top += offset
                    dst.bottom += offset
                    remain[1] = offset.toInt()
                } else {
                    remain[1] = 0
                }
            }
        } else {
            remain[1] = dy
        }
        if (dx != remain[0] || dy != remain[1]) {
            positionInRootDirty = true
            invalidate()
        }
    }

    fun scale(focusX: Float, focusY: Float, factor: Float) {
        if (!ensureScaleOffset()) return
        if ((scale == SCALE_MAX && factor >= 1f) || (scale == SCALE_MIN && factor < 1f)) return
        val newScale = MathUtils.clamp(scale * factor, SCALE_MIN, SCALE_MAX)
        scale = newScale
        val left = focusX - (focusX - dst.left) * factor
        val top = focusY - (focusY - dst.top) * factor
        val texture = imageTexture ?: return
        dst.set(left, top, left + texture.getWidth() * newScale, top + texture.getHeight() * newScale)
        adjustPosition()
        positionInRootDirty = true
        invalidate()
    }

    private fun applyPositionInRoot(texture: ImageTexture) {
        val width = texture.getWidth()
        val height = texture.getHeight()
        dstActual.set(dst)
        getValidRect(validRect)
        if (dstActual.intersect(validRect.left.toFloat(), validRect.top.toFloat(), validRect.right.toFloat(), validRect.bottom.toFloat())) {
            srcActual.left = MathUtils.lerp(0, width, MathUtils.delerp(dst.left, dst.right, dstActual.left)).toFloat()
            srcActual.right = MathUtils.lerp(0, width, MathUtils.delerp(dst.left, dst.right, dstActual.right)).toFloat()
            srcActual.top = MathUtils.lerp(0, height, MathUtils.delerp(dst.top, dst.bottom, dstActual.top)).toFloat()
            srcActual.bottom = MathUtils.lerp(0, height, MathUtils.delerp(dst.top, dst.bottom, dstActual.bottom)).toFloat()
        } else {
            srcActual.setEmpty()
            dstActual.setEmpty()
        }
        positionInRootDirty = false
    }

    override fun onRender(canvas: GLCanvas) {
        val texture = imageTexture ?: return
        if (scaleOffsetDirty) setScaleOffset(scaleMode, startPosition, scaleValue)
        if (positionInRootDirty) applyPositionInRoot(texture)
        if (!srcActual.isEmpty) texture.draw(canvas, srcActual, dstActual)
    }

    override fun invalidateImageTexture(who: ImageTexture) = invalidate()

    fun setCustomPlace(dst: RectF) {
        enableCustomPlace = true
        this.dst.set(dst)
        scaleOffsetDirty = false
        positionInRootDirty = true
        invalidate()
    }

    fun disableCustomPlace() {
        if (enableCustomPlace) {
            enableCustomPlace = false
            scaleOffsetDirty = true
            requestLayout()
        }
    }

    companion object {
        const val SCALE_ORIGIN = 0
        const val SCALE_FIT_WIDTH = 1
        const val SCALE_FIT_HEIGHT = 2
        const val SCALE_FIT = 3
        const val SCALE_FIXED = 4
        const val START_POSITION_TOP_LEFT = 0
        const val START_POSITION_TOP_RIGHT = 1
        const val START_POSITION_BOTTOM_LEFT = 2
        const val START_POSITION_BOTTOM_RIGHT = 3
        const val START_POSITION_CENTER = 4
        private const val SCALE_MIN = 0.1f
        private const val SCALE_MAX = 10f
    }
}
