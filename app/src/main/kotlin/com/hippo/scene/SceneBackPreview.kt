/*
 * Copyright 2027 Moedog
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
package com.hippo.scene

import android.animation.RectEvaluator
import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.AnimationUtils
import android.view.animation.LinearInterpolator
import android.view.animation.Transformation
import android.widget.ImageView
import androidx.core.animation.doOnEnd
import androidx.core.view.descendants
import androidx.core.view.doOnPreDraw
import com.hippo.ehviewer.R
import com.hippo.util.isAtLeastQ
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

internal class SceneBackPreview(
    val current: SceneFragment,
    val previous: SceneFragment,
    private val finish: () -> Unit,
) {
    private val front = current.requireView()
    private val back = previous.requireView()
    private val container = front.parent as ViewGroup
    private val exit = AnimationUtils.loadAnimation(front.context, R.anim.scene_close_exit).apply {
        initialize(front.width, front.height, container.width, container.height)
        startTime = 0L
    }
    private val frame = Transformation()
    private val source = current.backTransition()?.sharedImage(previous)
    private val fade = AccelerateDecelerateInterpolator()
    private var image: SharedImage? = null
    private var ready = false
    private var progress = 0f
    private var animator: ValueAnimator? = null
    var committed = false
        private set
    val isSettling get() = animator != null

    // The list restores its scroll position and binds the matching thumbnail during layout.
    private val preDraw = back.doOnPreDraw {
        val name = source?.transitionName
        if (source != null && name != null && back is ViewGroup) {
            val target = back.descendants.filterIsInstance<ImageView>().firstOrNull {
                it.transitionName == name && it.isShown && it.getGlobalVisibleRect(Rect())
            }
            if (target != null && source.drawable != null) {
                image = SharedImage(container, source, target)
            }
        }
        ready = true
        seek(progress)
    }

    fun seek(value: Float) {
        progress = value.coerceIn(0f, 1f)
        if (!ready) return
        val shared = image
        if (shared == null) {
            // Sample the same XML animation used by a non-interactive pop, including its alpha delay.
            exit.getTransformation((exit.duration * progress).roundToLong(), frame)
            if (isAtLeastQ) front.animationMatrix = frame.matrix
            front.alpha = frame.alpha
        } else {
            val fraction = fade.getInterpolation(progress)
            front.alpha = 1f - fraction
            back.alpha = fraction
            shared.seek(fraction)
        }
    }

    fun settle(commit: Boolean) {
        committed = commit
        val end = if (commit) 1f else 0f
        if (end == progress) return finish()
        val animation = ValueAnimator.ofFloat(progress, end)
        animator = animation
        val duration = if (image != null || (!ready && source != null)) animation.duration else exit.duration
        animation.duration = (duration * abs(end - progress)).roundToLong()
        animation.interpolator = LinearInterpolator()
        animation.addUpdateListener { seek(it.animatedValue as Float) }
        animation.doOnEnd { finish() }
        animation.start()
    }

    fun dispose() {
        preDraw.removeListener()
        animator?.removeAllListeners()
        animator?.cancel()
        image?.dispose()
        if (isAtLeastQ) front.animationMatrix = null
        front.alpha = 1f
        back.alpha = 1f
    }

    // ChangeTransform cannot be sought across different parents. Draw the image once above both
    // scenes, interpolating its window bounds and FIT_CENTER / CENTER_CROP matrices together.
    private class SharedImage(
        private val container: ViewGroup,
        private val source: ImageView,
        private val target: ImageView,
    ) : View(container.context) {
        private val drawable = source.drawable
        private val from = boundsOf(source)
        private val to = boundsOf(target)
        private val bounds = RectEvaluator(Rect())
        private val startMatrix = FloatArray(9).also(source.imageMatrix::getValues)
        private val endMatrix = FloatArray(9).also { values ->
            // A restored list item may still be waiting for its image request on the first frame.
            val width = drawable.intrinsicWidth
            val height = drawable.intrinsicHeight
            if (target.scaleType == ImageView.ScaleType.CENTER_CROP && width > 0 && height > 0) {
                val scale = maxOf(target.width.toFloat() / width, target.height.toFloat() / height)
                val dx = ((target.width - width * scale) / 2).roundToInt()
                val dy = ((target.height - height * scale) / 2).roundToInt()
                Matrix().apply {
                    setScale(scale, scale)
                    postTranslate(dx.toFloat(), dy.toFloat())
                }.getValues(values)
            } else {
                target.imageMatrix.getValues(values)
            }
        }
        private val values = FloatArray(9)
        private val transform = Matrix()

        init {
            source.alpha = 0f
            target.alpha = 0f
            container.overlay.add(this)
        }

        private fun boundsOf(view: View): Rect {
            val location = IntArray(2)
            container.getLocationInWindow(location)
            val x = location[0]
            val y = location[1]
            view.getLocationInWindow(location)
            return Rect(0, 0, view.width, view.height).apply { offset(location[0] - x, location[1] - y) }
        }

        fun seek(fraction: Float) {
            val rect = bounds.evaluate(fraction, from, to)
            layout(rect.left, rect.top, rect.right, rect.bottom)
            for (i in values.indices) values[i] = startMatrix[i] + (endMatrix[i] - startMatrix[i]) * fraction
            transform.setValues(values)
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            canvas.clipRect(0, 0, width, height)
            canvas.concat(transform)
            drawable.draw(canvas)
        }

        fun dispose() {
            container.overlay.remove(this)
            source.alpha = 1f
            target.alpha = 1f
        }
    }
}
