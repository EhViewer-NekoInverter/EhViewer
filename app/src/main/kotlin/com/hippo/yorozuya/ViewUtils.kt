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

package com.hippo.yorozuya

import android.app.Activity
import android.app.Dialog
import android.view.View
import android.view.ViewGroup
import androidx.annotation.IdRes
import java.util.concurrent.atomic.AtomicInteger

object ViewUtils {
    const val MAX_SIZE = Int.MAX_VALUE and (0x3 shl 30).inv()
    private val nextGeneratedId = AtomicInteger(1)

    fun locationInAncestor(view: View, location: IntArray, ancestor: View?) {
        locationInAncestor(view, location) { it === ancestor }
    }

    fun locationInAncestor(view: View, location: IntArray, ancestorId: Int) {
        locationInAncestor(view, location) { it.id == ancestorId }
    }

    private inline fun locationInAncestor(
        view: View,
        location: IntArray,
        isAncestor: (View) -> Boolean,
    ) {
        require(location.size >= 2) { "location must be an array of two integers" }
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

    fun removeFromParent(view: View?) {
        (view?.parent as? ViewGroup)?.removeView(view)
    }

    fun measureView(view: View, width: Int, height: Int) {
        fun spec(size: Int): Int = if (size == ViewGroup.LayoutParams.WRAP_CONTENT) {
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        } else {
            View.MeasureSpec.makeMeasureSpec(size.coerceAtLeast(0), View.MeasureSpec.EXACTLY)
        }
        view.measure(spec(width), spec(height))
    }

    fun generateViewId(): Int {
        while (true) {
            val result = nextGeneratedId.get()
            val next = if (result + 1 > 0x00ffffff) 1 else result + 1
            if (nextGeneratedId.compareAndSet(result, next)) return result
        }
    }

    fun translationYBy(view: View, offset: Float) {
        view.translationY += offset
    }

    fun bottomWithTranslation(view: View): Float = view.bottom + view.translationY

    fun requireViewById(activity: Activity, @IdRes id: Int): View = checkNotNull(activity.findViewById(id)) { "Can't find view with id: $id" }

    fun requireViewById(dialog: Dialog?, @IdRes id: Int): View = checkNotNull(checkNotNull(dialog).findViewById(id)) { "Can't find view with id: $id" }

    fun requireViewById(view: View?, @IdRes id: Int): View = checkNotNull(checkNotNull(view).findViewById(id)) { "Can't find view with id: $id" }
}
