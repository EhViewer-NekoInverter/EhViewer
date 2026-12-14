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
package com.hippo.scene

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import com.hippo.ehviewer.R
import java.lang.reflect.Field

open class StageLayout(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(
    context,
    attrs,
    defStyleAttr,
) {
    private val disappearingChildrenField = getDisappearingChildrenField()
    private var superDisappearingChildren: ArrayList<View>? = null
    private val sortedScenes = ArrayList<View>()
    private val dumpView: View?
    private var drawSortedScenes = false

    init {
        dumpView = disappearingChildrenField?.let {
            View(context).also { addView(it, LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT) }
        }
    }

    @SuppressLint("DiscouragedPrivateApi")
    private fun getDisappearingChildrenField(): Field? = try {
        ViewGroup::class.java.getDeclaredField("mDisappearingChildren").apply {
            isAccessible = true
        }
    } catch (e: NoSuchFieldException) {
        Log.e(TAG, "Error", e)
        null
    } catch (e: SecurityException) {
        Log.e(TAG, "Error", e)
        null
    }

    private fun loadSuperDisappearingChildren() {
        val field = disappearingChildrenField
        if (field == null || superDisappearingChildren != null) {
            return
        }
        try {
            @Suppress("UNCHECKED_CAST")
            superDisappearingChildren = field[this] as ArrayList<View>?
        } catch (e: IllegalAccessException) {
            Log.e(TAG, "Error", e)
        }
    }

    private fun beforeDispatchDraw(): Boolean {
        loadSuperDisappearingChildren()
        val disappearingChildren = superDisappearingChildren
        if (disappearingChildren.isNullOrEmpty() || childCount <= 1) {
            return false
        }

        val stage = context as? StageActivity ?: return false

        for (i in 1 until childCount) {
            val view = getChildAt(i)
            if (view.getTag(R.id.fragment_tag) != null) {
                sortedScenes.add(view)
            }
        }
        disappearingChildren.forEach { view ->
            if (view.getTag(R.id.fragment_tag) != null) {
                sortedScenes.add(view)
            }
        }
        stage.sortSceneViews(sortedScenes)
        return true
    }

    private fun afterDispatchDraw() {
        sortedScenes.clear()
    }

    override fun dispatchDraw(canvas: Canvas) {
        drawSortedScenes = beforeDispatchDraw()
        super.dispatchDraw(canvas)
        afterDispatchDraw()
        drawSortedScenes = false
    }

    override fun drawChild(canvas: Canvas, child: View, drawingTime: Long): Boolean {
        if (drawSortedScenes) {
            if (child === dumpView) {
                return sortedScenes.fold(false) { more, scene ->
                    super.drawChild(canvas, scene, drawingTime) or more
                }
            } else if (child in sortedScenes) {
                return false
            }
        }
        return super.drawChild(canvas, child, drawingTime)
    }

    companion object {
        private val TAG = StageLayout::class.java.simpleName
    }
}
