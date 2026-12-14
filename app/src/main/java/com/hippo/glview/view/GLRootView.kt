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
import android.graphics.Matrix
import android.graphics.PixelFormat
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.os.Parcelable
import android.os.Process
import android.os.SystemClock
import android.util.AttributeSet
import android.util.Log
import android.util.SparseArray
import android.view.MotionEvent
import android.view.SurfaceHolder
import com.hippo.glview.anim.CanvasAnimation
import com.hippo.glview.glrenderer.BasicTexture
import com.hippo.glview.glrenderer.GLCanvas
import com.hippo.glview.glrenderer.GLES11Canvas
import com.hippo.glview.glrenderer.GLES20Canvas
import com.hippo.glview.glrenderer.UploadedTexture
import com.hippo.glview.util.GalleryUtils
import java.util.ArrayDeque
import java.util.concurrent.locks.ReentrantLock
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLContext
import javax.microedition.khronos.egl.EGLDisplay
import javax.microedition.khronos.opengles.GL10
import javax.microedition.khronos.opengles.GL11
import kotlin.concurrent.withLock

// Rendering runs on the GL thread; entry points shared with the UI use renderLock.
open class GLRootView(context: Context, attrs: AttributeSet? = null) :
    GLSurfaceView(context, attrs), GLRoot {
    private val compensationMatrix = Matrix()
    private val animations = ArrayList<CanvasAnimation>()
    private val idleListeners = ArrayDeque<GLRoot.OnGLIdleListener>()
    private val idleRunner = IdleRunner()
    private val renderLock = ReentrantLock()
    private val freezeCondition = renderLock.newCondition()
    private val requestRenderOnAnimationFrame = Runnable { superRequestRender() }
    private var frameCount = 0
    private var frameCountingStart = 0L
    private var invalidateColor = 0
    private var gl: GL11? = null
    private var canvas: GLCanvas? = null
    private var contentView: GLView? = null
    private var orientationSource: OrientationSource? = null
    private var compensation = 0
    private var displayRotation = 0
    private var flags = FLAG_NEED_LAYOUT

    @Volatile
    private var renderRequested = false
    private var freeze = false
    private var inDownState = false
    private var eglContextClientVersion = 0

    init {
        flags = flags or FLAG_INITIALIZED
        background = null
        setEGLConfigChooser(ConfigChooser())
        setEGLContextFactory(ContextFactory())
        setRenderer(GLRootRenderer())
        holder.setFormat(PixelFormat.RGB_888)
    }

    override fun registerLaunchedAnimation(animation: CanvasAnimation) {
        animations.add(animation)
    }

    override fun addOnGLIdleListener(listener: GLRoot.OnGLIdleListener) {
        synchronized(idleListeners) {
            idleListeners.addLast(listener)
            if (canvas != null) idleRunner.enable()
        }
    }

    override fun setContentPane(content: GLView?) {
        if (contentView === content) return
        contentView?.let {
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
        contentView = content
        if (content != null) {
            content.attachToRoot(this)
            requestLayoutContentPane()
        }
    }

    override fun requestRenderForced() {
        superRequestRender()
    }

    override fun requestRender() {
        if (DEBUG_INVALIDATE) {
            val caller = Thread.currentThread().stackTrace[4]
            Log.d(TAG, "invalidate: ${caller.fileName}:${caller.lineNumber} ")
        }
        if (renderRequested) return
        renderRequested = true
        postOnAnimation(requestRenderOnAnimationFrame)
    }

    private fun superRequestRender() {
        super.requestRender()
    }

    override fun requestLayoutContentPane() {
        renderLock.withLock {
            if (contentView == null || flags and FLAG_NEED_LAYOUT != 0) return
            if (flags and FLAG_INITIALIZED == 0) return
            flags = flags or FLAG_NEED_LAYOUT
            requestRender()
        }
    }

    private fun layoutContentPane() {
        flags = flags and FLAG_NEED_LAYOUT.inv()
        var width = getWidth()
        var height = getHeight()
        val source = orientationSource
        val rotation = source?.getDisplayRotation() ?: 0
        val newCompensation = source?.getCompensation() ?: 0
        if (compensation != newCompensation) {
            compensation = newCompensation
            if (compensation % 180 != 0) {
                compensationMatrix.setRotate(compensation.toFloat())
                compensationMatrix.preTranslate((-width).toFloat() / 2, (-height).toFloat() / 2)
                compensationMatrix.postTranslate(height.toFloat() / 2, width.toFloat() / 2)
            } else {
                compensationMatrix.setRotate(compensation.toFloat(), width.toFloat() / 2, height.toFloat() / 2)
            }
        }
        displayRotation = rotation
        if (compensation % 180 != 0) {
            val oldWidth = width
            width = height
            height = oldWidth
        }
        Log.i(TAG, "layout content pane ${width}x$height (compensation $compensation)")
        val content = contentView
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

    private fun outputFps() {
        val now = System.nanoTime()
        if (frameCountingStart == 0L) {
            frameCountingStart = now
        } else if (now - frameCountingStart > 1_000_000_000L) {
            Log.d(TAG, "fps: ${frameCount.toDouble() * 1_000_000_000 / (now - frameCountingStart)}")
            frameCountingStart = now
            frameCount = 0
        }
        frameCount++
    }

    private fun onDrawFrameLocked() {
        if (DEBUG_FPS) outputFps()
        val currentCanvas = checkNotNull(canvas)
        currentCanvas.deleteRecycledResources()
        UploadedTexture.resetUploadLimit()
        renderRequested = false
        val sourceRotation = orientationSource?.getDisplayRotation()
        if ((sourceRotation != null && displayRotation != sourceRotation) ||
            flags and FLAG_NEED_LAYOUT != 0
        ) {
            layoutContentPane()
        }
        currentCanvas.save(GLCanvas.SAVE_FLAG_ALL)
        rotateCanvas(-compensation)
        val content = contentView
        if (content != null) content.render(currentCanvas) else currentCanvas.clearBuffer()
        currentCanvas.restore()
        if (animations.isNotEmpty()) {
            val now = AnimationTime.get()
            for (i in 0 until animations.size) animations[i].setStartTime(now)
            animations.clear()
        }
        if (UploadedTexture.uploadLimitReached()) requestRender()
        synchronized(idleListeners) {
            if (idleListeners.isNotEmpty()) idleRunner.enable()
        }
        if (DEBUG_INVALIDATE) {
            currentCanvas.fillRect(10f, 10f, 5f, 5f, invalidateColor)
            invalidateColor = invalidateColor.inv()
        }
        if (DEBUG_DRAWING_STAT) currentCanvas.dumpStatisticsAndClear()
    }

    private fun rotateCanvas(degrees: Int) {
        if (degrees == 0) return
        val centerX = getWidth() / 2
        val centerY = getHeight() / 2
        val currentCanvas = checkNotNull(canvas)
        currentCanvas.translate(centerX.toFloat(), centerY.toFloat())
        currentCanvas.rotate(degrees.toFloat(), 0f, 0f, 1f)
        if (degrees % 180 != 0) {
            currentCanvas.translate((-centerY).toFloat(), (-centerX).toFloat())
        } else {
            currentCanvas.translate((-centerX).toFloat(), (-centerY).toFloat())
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
        val transformed = if (compensation != 0) {
            MotionEvent.obtain(event).apply { transform(compensationMatrix) }
        } else {
            event
        }
        return renderLock.withLock {
            val handled = contentView?.dispatchRootTouchEvent(transformed) ?: false
            if (action == MotionEvent.ACTION_DOWN && handled) inDownState = true
            handled
        }
    }

    override fun lockRenderThread() {
        renderLock.lock()
    }

    override fun unlockRenderThread() {
        renderLock.unlock()
    }

    override fun onPause() {
        unfreeze()
        contentView?.pause()
        super.onPause()
    }

    override fun onResume() {
        contentView?.resume()
        super.onResume()
    }

    override fun setOrientationSource(source: OrientationSource?) {
        orientationSource = source
    }

    override fun getDisplayRotation(): Int = displayRotation

    override fun getCompensation(): Int = compensation

    override fun getCompensationMatrix(): Matrix = compensationMatrix

    override fun freeze() {
        renderLock.withLock { freeze = true }
    }

    override fun unfreeze() {
        renderLock.withLock {
            freeze = false
            freezeCondition.signalAll()
        }
    }

    @Suppress("DEPRECATION")
    override fun setLightsOutMode(enabled: Boolean) {
        systemUiVisibility = if (enabled) SYSTEM_UI_FLAG_FULLSCREEN or SYSTEM_UI_FLAG_LAYOUT_STABLE else 0
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, w: Int, h: Int) {
        unfreeze()
        super.surfaceChanged(holder, format, w, h)
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        unfreeze()
        super.surfaceCreated(holder)
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        unfreeze()
        super.surfaceDestroyed(holder)
    }

    override fun onDetachedFromWindow() {
        unfreeze()
        super.onDetachedFromWindow()
    }

    override fun dispatchSaveInstanceState(container: SparseArray<Parcelable>) {
        super.dispatchSaveInstanceState(container)
        contentView?.saveHierarchyState(container)
    }

    override fun dispatchRestoreInstanceState(container: SparseArray<Parcelable>) {
        super.dispatchRestoreInstanceState(container)
        contentView?.restoreHierarchyState(container)
    }

    protected override fun finalize() {
        try {
            unfreeze()
        } finally {
            super.finalize()
        }
    }

    private inner class GLRootRenderer : Renderer {
        override fun onSurfaceCreated(gl1: GL10, config: EGLConfig) {
            val currentGl = gl1 as GL11
            if (gl != null) Log.i(TAG, "GLObject has changed from $gl to $currentGl")
            renderLock.withLock {
                gl = currentGl
                canvas = if (eglContextClientVersion == 2) GLES20Canvas() else GLES11Canvas(currentGl)
                BasicTexture.invalidateAllTextures()
            }
            renderMode = if (DEBUG_FPS) RENDERMODE_CONTINUOUSLY else RENDERMODE_WHEN_DIRTY
        }

        override fun onSurfaceChanged(gl1: GL10, width: Int, height: Int) {
            Log.i(TAG, "onSurfaceChanged: ${width}x$height, gl10: $gl1")
            Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY)
            GalleryUtils.setRenderThread()
            val currentGl = gl1 as GL11
            check(gl === currentGl)
            checkNotNull(canvas).setSize(width, height)
        }

        override fun onDrawFrame(gl: GL10) {
            AnimationTime.update()
            val start = System.nanoTime()
            renderLock.withLock {
                while (freeze) freezeCondition.awaitUninterruptibly()
                onDrawFrameLocked()
            }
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

    private inner class ConfigChooser : EGLConfigChooser {
        private val value = IntArray(1)

        override fun chooseConfig(egl: EGL10, display: EGLDisplay): EGLConfig {
            val count = IntArray(1)
            val spec = intArrayOf(EGL10.EGL_NONE)
            require(egl.eglChooseConfig(display, spec, null, 0, count)) { "eglChooseConfig failed" }
            val numConfigs = count[0]
            require(numConfigs > 0) { "No configs match configSpec" }
            val configs = arrayOfNulls<EGLConfig>(numConfigs)
            require(egl.eglChooseConfig(display, spec, configs, numConfigs, count)) { "eglChooseConfig#2 failed" }
            val config = chooseConfig(egl, display, configs)
            val renderableType = findConfigAttrib(egl, display, config, EGL10.EGL_RENDERABLE_TYPE)
            eglContextClientVersion = if (renderableType and 0x0004 == 0x0004) 2 else 1
            return config
        }

        private fun chooseConfig(egl: EGL10, display: EGLDisplay, configs: Array<EGLConfig?>): EGLConfig {
            var configIndex = 0
            var maxScore = 0
            for (i in configs.indices) {
                val config = requireNotNull(configs[i])
                val red = findConfigAttrib(egl, display, config, EGL10.EGL_RED_SIZE)
                val green = findConfigAttrib(egl, display, config, EGL10.EGL_GREEN_SIZE)
                val blue = findConfigAttrib(egl, display, config, EGL10.EGL_BLUE_SIZE)
                val alpha = findConfigAttrib(egl, display, config, EGL10.EGL_ALPHA_SIZE)
                val sampleBuffers = findConfigAttrib(egl, display, config, EGL10.EGL_SAMPLE_BUFFERS)
                val samples = findConfigAttrib(egl, display, config, EGL10.EGL_SAMPLES)
                val depth = findConfigAttrib(egl, display, config, EGL10.EGL_DEPTH_SIZE)
                val stencil = findConfigAttrib(egl, display, config, EGL10.EGL_STENCIL_SIZE)
                val score = red + green + blue + alpha + sampleBuffers + samples - depth - stencil
                if (score > maxScore) {
                    maxScore = score
                    configIndex = i
                }
            }
            return requireNotNull(configs[configIndex]) { "No config chosen" }
        }

        private fun findConfigAttrib(egl: EGL10, display: EGLDisplay, config: EGLConfig, attribute: Int): Int = if (egl.eglGetConfigAttrib(display, config, attribute, value)) value[0] else 0
    }

    private inner class ContextFactory : EGLContextFactory {
        override fun createContext(egl: EGL10, display: EGLDisplay, config: EGLConfig): EGLContext {
            val attributes = intArrayOf(EGL_CONTEXT_CLIENT_VERSION, eglContextClientVersion, EGL10.EGL_NONE)
            return egl.eglCreateContext(
                display,
                config,
                EGL10.EGL_NO_CONTEXT,
                if (eglContextClientVersion != 0) attributes else null,
            )
        }

        override fun destroyContext(egl: EGL10, display: EGLDisplay, context: EGLContext) {
            if (!egl.eglDestroyContext(display, context)) {
                Log.e("DefaultContextFactory", "display:$display context: $context")
                throw RuntimeException("eglDestroyContex failed: ${GLUtils.getEGLErrorString(egl.eglGetError())}")
            }
        }
    }

    companion object {
        private const val TAG = "GLRootView"
        private const val DEBUG_FPS = false
        private const val DEBUG_INVALIDATE = false
        private const val DEBUG_DRAWING_STAT = false
        private const val FLAG_INITIALIZED = 1
        private const val FLAG_NEED_LAYOUT = 2
        private const val EGL_CONTEXT_CLIENT_VERSION = 0x3098
    }
}
