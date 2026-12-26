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

package com.hippo.glview.view

import android.content.Context
import android.graphics.PixelFormat
import android.opengl.GLSurfaceView
import android.os.Process
import android.os.SystemClock
import android.util.AttributeSet
import android.util.Log
import android.view.MotionEvent
import com.hippo.glview.anim.CanvasAnimation
import com.hippo.glview.glrenderer.BasicTexture
import com.hippo.glview.glrenderer.GLCanvas
import com.hippo.glview.util.GalleryUtils
import java.util.concurrent.locks.ReentrantLock
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLDisplay
import javax.microedition.khronos.opengles.GL10
import kotlin.concurrent.withLock

/** Hosts a [GLView] tree. Rendering runs on the GL thread; entry points shared with the UI use [renderLock]. */
class GLRootView(context: Context, attrs: AttributeSet? = null) : GLSurfaceView(context, attrs) {
    private val animations = ArrayList<CanvasAnimation>()
    private val idleListeners = ArrayDeque<OnGLIdleListener>()
    private val idleRunner = IdleRunner()
    private val renderLock = ReentrantLock()
    private val requestRenderOnAnimationFrame = Runnable { super.requestRender() }
    private var canvas: GLCanvas? = null
    private var needLayout = true
    private var inDownState = false

    @Volatile
    private var renderRequested = false

    var contentPane: GLView? = null
        set(value) {
            if (field === value) return
            field?.let {
                if (inDownState) {
                    val now = SystemClock.uptimeMillis()
                    val cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
                    it.dispatchRootTouchEvent(cancel)
                    cancel.recycle()
                    inDownState = false
                }
                it.detachFromRoot()
                BasicTexture.yieldAllTextures()
            }
            field = value
            if (value != null) {
                value.attachToRoot(this)
                requestLayoutContentPane()
            }
        }

    init {
        background = null
        setEGLContextClientVersion(2)
        setEGLConfigChooser(ConfigChooser())
        setRenderer(GLRootRenderer())
        renderMode = RENDERMODE_WHEN_DIRTY
        holder.setFormat(PixelFormat.RGB_888)
    }

    fun registerLaunchedAnimation(animation: CanvasAnimation) {
        animations.add(animation)
    }

    fun addOnGLIdleListener(listener: OnGLIdleListener) {
        synchronized(idleListeners) {
            idleListeners.addLast(listener)
            if (canvas != null) idleRunner.enable()
        }
    }

    /** Coalesces render requests so that at most one is posted per animation frame. */
    override fun requestRender() {
        if (renderRequested) return
        renderRequested = true
        postOnAnimation(requestRenderOnAnimationFrame)
    }

    fun requestLayoutContentPane() {
        renderLock.withLock {
            if (contentPane == null || needLayout) return
            needLayout = true
            requestRender()
        }
    }

    private fun layoutContentPane() {
        needLayout = false
        val width = width
        val height = height
        Log.i(TAG, "layout content pane ${width}x$height")
        val content = contentPane
        if (content != null && width != 0 && height != 0) {
            content.measure(
                GLView.MeasureSpec.makeMeasureSpec(width, GLView.MeasureSpec.EXACTLY),
                GLView.MeasureSpec.makeMeasureSpec(height, GLView.MeasureSpec.EXACTLY),
            )
            content.layout(0, 0, width, height)
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        if (changed) requestLayoutContentPane()
    }

    private fun onDrawFrameLocked() {
        val canvas = checkNotNull(canvas)
        canvas.deleteRecycledResources()
        renderRequested = false
        if (needLayout) layoutContentPane()
        canvas.save()
        contentPane?.render(canvas) ?: canvas.clearBuffer()
        canvas.restore()
        if (animations.isNotEmpty()) {
            val now = AnimationTime.now
            for (animation in animations) animation.setStartTime(now)
            animations.clear()
        }
        synchronized(idleListeners) {
            if (idleListeners.isNotEmpty()) idleRunner.enable()
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        val action = event.action
        if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_UP) {
            inDownState = false
        } else if (!inDownState && action != MotionEvent.ACTION_DOWN) {
            return false
        }
        return renderLock.withLock {
            val handled = contentPane?.dispatchRootTouchEvent(event) ?: false
            if (action == MotionEvent.ACTION_DOWN && handled) inDownState = true
            handled
        }
    }

    override fun onPause() {
        contentPane?.onPause()
        super.onPause()
    }

    override fun onResume() {
        contentPane?.onResume()
        super.onResume()
    }

    fun interface OnGLIdleListener {
        /** Called on the GL thread when it has nothing to draw; returns true to stay in the queue. */
        fun onGLIdle(canvas: GLCanvas, renderRequested: Boolean): Boolean
    }

    private inner class GLRootRenderer : Renderer {
        override fun onSurfaceCreated(gl: GL10, config: EGLConfig) {
            renderLock.withLock {
                canvas = GLCanvas()
                BasicTexture.invalidateAllTextures()
            }
        }

        override fun onSurfaceChanged(gl: GL10, width: Int, height: Int) {
            Log.i(TAG, "onSurfaceChanged: ${width}x$height")
            Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY)
            GalleryUtils.setRenderThread()
            checkNotNull(canvas).setSize(width, height)
        }

        override fun onDrawFrame(gl: GL10) {
            AnimationTime.update()
            val start = System.nanoTime()
            renderLock.withLock { onDrawFrameLocked() }
            val duration = (System.nanoTime() - start) / 1_000_000
            if (duration > 100) Log.v(TAG, "--- $duration ---")
        }
    }

    private inner class IdleRunner : Runnable {
        private var active = false

        override fun run() {
            val listener = synchronized(idleListeners) {
                active = false
                if (idleListeners.isEmpty()) return
                idleListeners.removeFirst()
            }
            val keepInQueue = renderLock.withLock {
                listener.onGLIdle(checkNotNull(canvas), renderRequested)
            }
            synchronized(idleListeners) {
                if (keepInQueue) idleListeners.addLast(listener)
                if (!renderRequested && idleListeners.isNotEmpty()) enable()
            }
        }

        fun enable() {
            if (active) return
            active = true
            queueEvent(this)
        }
    }

    /** Prefers configs with more color and multisample bits and without depth or stencil. */
    private class ConfigChooser : EGLConfigChooser {
        private val value = IntArray(1)

        override fun chooseConfig(egl: EGL10, display: EGLDisplay): EGLConfig {
            val count = IntArray(1)
            val spec = intArrayOf(EGL10.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT, EGL10.EGL_NONE)
            require(egl.eglChooseConfig(display, spec, null, 0, count)) { "eglChooseConfig failed" }
            val numConfigs = count[0]
            require(numConfigs > 0) { "No configs match configSpec" }
            val configs = arrayOfNulls<EGLConfig>(numConfigs)
            require(egl.eglChooseConfig(display, spec, configs, numConfigs, count)) { "eglChooseConfig#2 failed" }
            return requireNotNull(configs.filterNotNull().maxByOrNull { score(egl, display, it) }) { "No config chosen" }
        }

        private fun score(egl: EGL10, display: EGLDisplay, config: EGLConfig): Int {
            fun attrib(attribute: Int) = if (egl.eglGetConfigAttrib(display, config, attribute, value)) value[0] else 0
            return attrib(EGL10.EGL_RED_SIZE) + attrib(EGL10.EGL_GREEN_SIZE) + attrib(EGL10.EGL_BLUE_SIZE) +
                attrib(EGL10.EGL_ALPHA_SIZE) + attrib(EGL10.EGL_SAMPLE_BUFFERS) + attrib(EGL10.EGL_SAMPLES) -
                attrib(EGL10.EGL_DEPTH_SIZE) - attrib(EGL10.EGL_STENCIL_SIZE)
        }
    }

    companion object {
        private const val TAG = "GLRootView"
        private const val EGL_OPENGL_ES2_BIT = 0x0004
    }
}
