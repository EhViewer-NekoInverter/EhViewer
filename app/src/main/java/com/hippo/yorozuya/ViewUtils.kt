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

@file:Suppress("ktlint:standard:function-naming")

package com.hippo.yorozuya

import android.app.Activity
import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import androidx.annotation.IdRes
import java.io.PrintWriter
import java.util.concurrent.atomic.AtomicInteger

object ViewUtils {
    const val MAX_SIZE = Int.MAX_VALUE and (0x3 shl 30).inv()
    private val nextGeneratedId = AtomicInteger(1)

    @JvmStatic
    fun getCenterInWindows(view: View, location: IntArray?) {
        getLocationInWindow(view, location)
        location!![0] += view.width / 2
        location[1] += view.height / 2
    }

    @JvmStatic
    fun getLocationInWindow(view: View, location: IntArray?) {
        getLocationInAncestor(view, location, android.R.id.content)
    }

    @JvmStatic
    fun getCenterInAncestor(view: View, location: IntArray?, ancestorId: Int) {
        getLocationInAncestor(view, location, ancestorId)
        location!![0] += view.width / 2
        location[1] += view.height / 2
    }

    @JvmStatic
    fun getLocationInAncestor(view: View, location: IntArray?, ancestorId: Int) {
        getLocationInAncestor(view, location) { it.id == ancestorId }
    }

    @JvmStatic
    fun getCenterInAncestor(view: View, location: IntArray?, ancestor: View?) {
        getLocationInAncestor(view, location, ancestor)
        location!![0] += view.width / 2
        location[1] += view.height / 2
    }

    @JvmStatic
    fun getLocationInAncestor(view: View, location: IntArray?, ancestor: View?) {
        getLocationInAncestor(view, location) { it === ancestor }
    }

    private inline fun getLocationInAncestor(view: View, location: IntArray?, isAncestor: (View) -> Boolean) {
        require(location != null && location.size >= 2) { "location must be an array of two integers" }
        var x = view.left.toFloat()
        var y = view.top.toFloat()
        var parent = view.parent
        while (parent is View) {
            if (isAncestor(parent)) break
            x -= parent.scrollX
            y -= parent.scrollY
            x += parent.left
            y += parent.top
            parent = parent.parent
        }
        location[0] = (x + 0.5f).toInt()
        location[1] = (y + 0.5f).toInt()
    }

    @JvmStatic
    fun getAncestor(view: View, id: Int): View? {
        var current = view
        while (true) {
            if (current.id == id) return current
            current = current.parent as? View ?: return null
        }
    }

    @JvmStatic
    fun getChild(view: View, id: Int): View? {
        if (view.id == id) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) getChild(view.getChildAt(i), id)?.let { return it }
        }
        return null
    }

    @JvmStatic
    fun getBitmapFromView(view: View): Bitmap {
        var width = view.width
        var height = view.height
        if (width == 0 && height == 0) {
            width = view.measuredWidth
            height = view.measuredHeight
        }
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.translate((-view.scrollX).toFloat(), (-view.scrollY).toFloat())
        view.draw(canvas)
        return bitmap
    }

    @JvmStatic
    fun removeFromParent(view: View?) {
        (view!!.parent as? ViewGroup)?.removeView(view)
    }

    @JvmStatic
    fun removeHardwareAccelerationSupport(view: View) {
        if (view.layerType != View.LAYER_TYPE_SOFTWARE) view.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
    }

    @JvmStatic
    fun addHardwareAccelerationSupport(view: View) {
        if (view.layerType != View.LAYER_TYPE_HARDWARE) view.setLayerType(View.LAYER_TYPE_HARDWARE, null)
    }

    @JvmStatic
    fun measureView(view: View, width: Int, height: Int) {
        fun spec(size: Int): Int = if (size == ViewGroup.LayoutParams.WRAP_CONTENT) {
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        } else {
            View.MeasureSpec.makeMeasureSpec(Math.max(size, 0), View.MeasureSpec.EXACTLY)
        }
        view.measure(spec(width), spec(height))
    }

    @JvmStatic
    fun isViewUnder(view: View?, x: Int, y: Int, slop: Int): Boolean {
        if (view == null) return false
        val tx = view.translationX
        val ty = view.translationY
        return x >= view.left + tx - slop && x < view.right + tx + slop &&
            y >= view.top + ty - slop && y < view.bottom + ty + slop
    }

    @JvmStatic
    fun getSuitableSize(size: Int, measureSpec: Int): Int {
        val specSize = View.MeasureSpec.getSize(measureSpec)
        return when (View.MeasureSpec.getMode(measureSpec)) {
            View.MeasureSpec.EXACTLY -> specSize
            View.MeasureSpec.AT_MOST -> if (size == 0) specSize else Math.min(size, specSize)
            else -> size
        }
    }

    @JvmStatic
    fun removeOnGlobalLayoutListener(observer: ViewTreeObserver, listener: ViewTreeObserver.OnGlobalLayoutListener) {
        observer.removeOnGlobalLayoutListener(listener)
    }

    @JvmStatic
    fun getIndexInParent(view: View): Int {
        val parent = view.parent as? ViewGroup ?: return -1
        for (i in 0 until parent.childCount) if (parent.getChildAt(i) === view) return i
        return -1
    }

    @JvmStatic
    fun transformPointToViewLocal(point: FloatArray, parent: View, child: View) {
        point[0] += parent.scrollX - child.left
        point[1] += parent.scrollY - child.top
    }

    @JvmStatic
    fun setEnabledRecursively(view: View, enabled: Boolean) {
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) setEnabledRecursively(view.getChildAt(i), enabled)
        }
        view.isEnabled = enabled
    }

    @JvmStatic
    fun dumpViewHierarchy(view: View, writer: PrintWriter) {
        dumpViewHierarchy(view, writer, "")
    }

    private fun dumpViewHierarchy(view: View, writer: PrintWriter, prefix: String) {
        writer.write(prefix)
        writer.write(view.javaClass.name)
        writer.write('\n'.code)
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) dumpViewHierarchy(view.getChildAt(i), writer, "$prefix    ")
        }
        writer.flush()
    }

    @JvmStatic
    fun generateViewId(): Int {
        while (true) {
            val result = nextGeneratedId.get()
            val next = if (result + 1 > 0x00ffffff) 1 else result + 1
            if (nextGeneratedId.compareAndSet(result, next)) return result
        }
    }

    @JvmStatic
    fun translationXBy(view: View, offset: Float) {
        view.translationX += offset
    }

    @JvmStatic
    fun translationYBy(view: View, offset: Float) {
        view.translationY += offset
    }

    @JvmStatic
    fun getX2(view: View): Float = view.right + view.translationX

    @JvmStatic
    fun getY2(view: View): Float = view.bottom + view.translationY

    @JvmStatic
    fun `$$`(activity: Activity, @IdRes id: Int): View = activity.findViewById(id) ?: throw NullPointerException("Can't find view with id: $id")

    @JvmStatic
    fun `$$`(dialog: Dialog?, @IdRes id: Int): View = dialog!!.findViewById(id) ?: throw NullPointerException("Can't find view with id: $id")

    @JvmStatic
    fun `$$`(view: View?, @IdRes id: Int): View = view!!.findViewById(id) ?: throw NullPointerException("Can't find view with id: $id")
}
