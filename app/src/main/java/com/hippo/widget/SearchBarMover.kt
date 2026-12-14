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

package com.hippo.widget

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.view.View
import androidx.recyclerview.widget.RecyclerView
import com.hippo.yorozuya.MathUtils
import com.hippo.yorozuya.ViewUtils

class SearchBarMover(private val helper: Helper, private val searchBar: View, vararg recyclerViews: RecyclerView) :
    RecyclerView.OnScrollListener() {
    private var show = false
    private var animator: ValueAnimator? = null

    init {
        recyclerViews.forEach { it.addOnScrollListener(this) }
    }

    fun cancelAnimation() {
        animator?.cancel()
    }

    override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
        if (newState == RecyclerView.SCROLL_STATE_IDLE && helper.isValidView(recyclerView)) {
            returnSearchBarPosition()
        }
    }

    override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
        if (helper.isValidView(recyclerView)) {
            val oldBottom = ViewUtils.bottomWithTranslation(searchBar).toInt()
            val offset = MathUtils.clamp(-dy, -oldBottom, -searchBar.translationY.toInt())
            if (offset != 0) ViewUtils.translationYBy(searchBar, offset.toFloat())
        }
    }

    fun returnSearchBarPosition(animation: Boolean = true) {
        if (searchBar.height == 0) return
        val show = if (helper.forceShowSearchBar()) {
            true
        } else {
            val recyclerView = helper.getValidRecyclerView() ?: return
            if (!recyclerView.isShown) {
                true
            } else if (recyclerView.computeVerticalScrollOffset() < searchBar.bottom) {
                true
            } else {
                ViewUtils.bottomWithTranslation(searchBar).toInt() > searchBar.height / 2
            }
        }
        val offset = if (show) -searchBar.translationY.toInt() else -ViewUtils.bottomWithTranslation(searchBar).toInt()
        move(show, offset, animation)
    }

    fun showSearchBar(animation: Boolean = true) {
        if (searchBar.height == 0) return
        move(true, -searchBar.translationY.toInt(), animation)
    }

    private fun move(show: Boolean, offset: Int, animation: Boolean) {
        if (offset == 0) return
        if (animation) {
            if (animator != null) {
                if (this.show == show) return
                animator?.cancel()
                animator = null
            }
            this.show = show
            val nextAnimator = ValueAnimator.ofInt(0, offset)
            nextAnimator.duration = 300L
            nextAnimator.addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    animator = null
                }
            })
            var lastValue = 0
            nextAnimator.addUpdateListener { animationValue ->
                val value = animationValue.animatedValue as Int
                val offsetStep = value - lastValue
                lastValue = value
                ViewUtils.translationYBy(searchBar, offsetStep.toFloat())
            }
            animator = nextAnimator
            nextAnimator.start()
        } else {
            animator?.cancel()
            ViewUtils.translationYBy(searchBar, offset.toFloat())
        }
    }

    interface Helper {
        fun isValidView(recyclerView: RecyclerView): Boolean

        fun getValidRecyclerView(): RecyclerView?

        fun forceShowSearchBar(): Boolean
    }
}
