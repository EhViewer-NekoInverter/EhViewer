/*
 * Copyright 2022 Tarsin Norbin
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

package com.hippo.ehviewer

import android.view.View
import androidx.core.view.WindowInsetsAnimationCompat
import androidx.core.view.WindowInsetsCompat
import com.hippo.yorozuya.MathUtils

class WindowInsetsAnimationHelper(dispatchMode: Int, private vararg val views: View?) :
    WindowInsetsAnimationCompat.Callback(dispatchMode) {
    private val startPaddings = HashMap<View, Int>()
    private val endPaddings = HashMap<View, Int>()
    private var animation: WindowInsetsAnimationCompat? = null

    override fun onPrepare(animation: WindowInsetsAnimationCompat) {
        super.onPrepare(animation)
        this.animation = animation
        for (view in views) {
            if (view != null) startPaddings[view] = view.paddingBottom
        }
    }

    override fun onStart(
        animation: WindowInsetsAnimationCompat,
        bounds: WindowInsetsAnimationCompat.BoundsCompat,
    ): WindowInsetsAnimationCompat.BoundsCompat {
        this.animation = animation
        for (view in views) {
            if (view == null) continue
            endPaddings[view] = view.paddingBottom
            val startPadding = startPaddings[view] ?: 0
            view.translationY = (-(startPadding - view.paddingBottom)).toFloat()
        }
        return bounds
    }

    override fun onProgress(
        insets: WindowInsetsCompat,
        runningAnimations: List<WindowInsetsAnimationCompat>,
    ): WindowInsetsCompat {
        val currentAnimation = animation ?: return insets
        if (runningAnimations.none { it.typeMask and WindowInsetsCompat.Type.ime() != 0 }) return insets
        for (view in views) {
            if (view == null) continue
            val startPadding = startPaddings[view] ?: 0
            val endPadding = endPaddings[view] ?: 0
            view.translationY = MathUtils.lerp(endPadding - startPadding, 0, currentAnimation.interpolatedFraction).toFloat()
        }
        return insets
    }

    override fun onEnd(animation: WindowInsetsAnimationCompat) {
        super.onEnd(animation)
        startPaddings.clear()
        endPaddings.clear()
        this.animation = null
        for (view in views) {
            if (view != null) view.translationY = 0f
        }
    }
}
