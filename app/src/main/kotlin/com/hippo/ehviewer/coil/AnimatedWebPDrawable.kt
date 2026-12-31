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
package com.hippo.ehviewer.coil

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.os.SystemClock
import androidx.core.graphics.createBitmap
import com.hippo.ehviewer.jni.webpAnimCreate
import com.hippo.ehviewer.jni.webpAnimDestroy
import com.hippo.ehviewer.jni.webpAnimNext
import java.nio.ByteBuffer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async

/**
 * An animated WebP, for the Android versions whose platform decoder can't play one.
 * It is drawn and released under the lock of the owning Image, so it needs no locking of its own.
 */
class AnimatedWebPDrawable private constructor(
    private var handle: Long,
    private val width: Int,
    private val height: Int,
) : Drawable(),
    Animatable {
    private var bitmap: Bitmap = createBitmap(width, height)
    private val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
    private var running = false
    private var hasFrame = false
    private var frameEnd = 0

    // How long the frame on show lasts, and when it ends
    private var frameDuration = 0
    private var frameDueUptime = 0L

    // The frame after the one on show is decoded in advance, so that showing it doesn't wait for the decoder.
    // The decoder is only used by one of them at a time: the first frame, then each pending one in turn.
    private var spare: Bitmap? = null
    private var pending: Deferred<Int>? = null

    @Volatile
    private var released = false

    override fun getIntrinsicWidth() = width

    override fun getIntrinsicHeight() = height

    override fun start() {
        if (running) return
        running = true
        if (hasFrame) frameDueUptime = SystemClock.uptimeMillis() + frameDuration
        invalidateSelf()
    }

    override fun stop() {
        running = false
    }

    override fun isRunning() = running

    fun release() {
        running = false
        released = true
        val decoding = pending
        pending = null
        // A decoding that is running can't be interrupted, and the decoder and the bitmaps have to outlive it
        if (decoding == null || decoding.isCompleted) {
            free()
        } else {
            decoding.cancel()
            decoding.invokeOnCompletion { free() }
        }
    }

    private fun free() {
        if (handle != 0L) {
            webpAnimDestroy(handle)
            handle = 0L
        }
        bitmap.recycle()
        spare?.recycle()
        spare = null
    }

    // Decodes the next frame into [target] and returns how long it lasts, or 0 if that failed
    private fun decodeNext(target: Bitmap): Int {
        val end = webpAnimNext(handle, target)
        if (end < 0) return 0
        // The end time restarts from zero when the animation loops
        val duration = (if (end >= frameEnd) end - frameEnd else end).coerceAtLeast(MIN_FRAME_DURATION_MS)
        frameEnd = end
        return duration
    }

    private fun decodeAhead() {
        val target = spare ?: createBitmap(width, height).also { spare = it }
        pending = scope.async { decodeNext(target) }
    }

    // Moves to the next frame when the current one is due. The callback has to be told when the frame
    // after is due on every call, as it may well be called a little before that time.
    private fun advance() {
        if (released || handle == 0L) return
        val now = SystemClock.uptimeMillis()
        if (!hasFrame) {
            frameDuration = decodeNext(bitmap).takeIf { it > 0 } ?: return
            hasFrame = true
            frameDueUptime = now + frameDuration
        }
        if (!running) return
        if (pending == null) decodeAhead()
        if (now >= frameDueUptime) {
            val decoding = pending
            if (decoding != null && !decoding.isCompleted) {
                // The decoder is behind, look again soon instead of waiting for it here
                scheduleSelf({ invalidateSelf() }, now + DECODE_RETRY_DELAY_MS)
                return
            }
            val duration = runCatching { decoding?.getCompleted() }.getOrNull() ?: 0
            if (duration == 0) {
                running = false
                return
            }
            val shown = bitmap
            bitmap = checkNotNull(spare)
            spare = shown
            // Counting from the due time instead of now keeps the pace from sinking, unless it can't keep up at all
            val base = if (now - frameDueUptime > duration) now else frameDueUptime
            frameDuration = duration
            frameDueUptime = base + duration
            decodeAhead()
        }
        scheduleSelf({ invalidateSelf() }, frameDueUptime)
    }

    override fun draw(canvas: Canvas) {
        if (released || bitmap.isRecycled) return
        advance()
        canvas.drawBitmap(bitmap, 0f, 0f, paint)
    }
    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
    }

    @Deprecated(
        "Deprecated in Java",
        ReplaceWith("PixelFormat.TRANSLUCENT", "android.graphics.PixelFormat"),
    )
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    companion object {
        private const val MIN_FRAME_DURATION_MS = 10

        private const val DECODE_RETRY_DELAY_MS = 4L

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(2))

        /** Returns null if [buffer] isn't an animated WebP that can be decoded. */
        fun create(buffer: ByteBuffer): AnimatedWebPDrawable? {
            val size = IntArray(2)
            val handle = webpAnimCreate(buffer, size)
            if (handle == 0L) return null
            return AnimatedWebPDrawable(handle, size[0], size[1])
        }
    }
}
