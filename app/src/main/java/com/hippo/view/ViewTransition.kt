/*
 * Copyright (C) 2015 Hippo Seven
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

package com.hippo.view

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.view.View
import android.view.ViewPropertyAnimator
import com.hippo.ehviewer.widget.SearchLayout
import com.hippo.widget.ContentLayout

open class ViewTransition(private vararg val views: View?) {
    @JvmField
    protected var mAnimator1: ViewPropertyAnimator? = null

    @JvmField
    protected var mAnimator2: ViewPropertyAnimator? = null

    private var shownView = -1
    private var onShowViewListener: OnShowViewListener? = null

    init {
        if (views.size < 2) throw IllegalStateException("You must pass view to ViewTransition")
        if (views.any { it == null }) throw IllegalStateException("Any View pass to ViewTransition must not be null")
        showView(0, false)
    }

    open fun setOnShowViewListener(listener: OnShowViewListener?) {
        onShowViewListener = listener
    }

    open val shownViewIndex: Int
        get() = shownView

    open fun showView(shownView: Int): Boolean = showView(shownView, true)

    open fun showView(shownView: Int, animation: Boolean): Boolean {
        if (shownView !in views.indices) {
            throw IndexOutOfBoundsException("Only ${views.size} view(s) in the ViewTransition, but attempt to show $shownView")
        }
        if (this.shownView == shownView) return false
        val oldShownView = this.shownView
        this.shownView = shownView
        mAnimator1?.cancel()
        mAnimator2?.cancel()
        if (animation) {
            startAnimations(views[oldShownView]!!, views[shownView]!!)
        } else {
            for (i in views.indices) {
                val view = views[i]!!
                if (i == shownView) {
                    view.alpha = 1f
                    view.visibility = View.VISIBLE
                } else {
                    view.alpha = 0f
                    view.visibility = View.GONE
                }
            }
        }
        onShowViewListener?.onShowView(views[oldShownView]!!, views[shownView]!!)
        return true
    }

    protected open fun startAnimations(hiddenView: View, shownView: View) {
        mAnimator1 = hiddenView.animate().alpha(0f)
        mAnimator1!!.setDuration(ANIMATE_TIME).setListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                hiddenView.visibility = View.GONE
                mAnimator1 = null
            }
        }).start()

        shownView.alpha = 0f
        shownView.visibility = View.VISIBLE
        mAnimator2 = shownView.animate().alpha(1f)
        mAnimator2!!.setDuration(ANIMATE_TIME).setListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                mAnimator2 = null
            }
        }).start()
    }

    fun interface OnShowViewListener {
        fun onShowView(hiddenView: View, shownView: View)
    }

    companion object {
        protected const val ANIMATE_TIME = 300L
    }
}

open class BringOutTransition(contentLayout: ContentLayout?, searchLayout: SearchLayout?) :
    ViewTransition(contentLayout, searchLayout) {
    override fun startAnimations(hiddenView: View, shownView: View) {
        mAnimator1 = hiddenView.animate().alpha(0f).scaleY(0.7f).scaleX(0.7f)
        mAnimator1!!.setDuration(ANIMATE_TIME).setListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                hiddenView.visibility = View.GONE
                mAnimator1 = null
            }
        }).start()

        shownView.alpha = 0f
        shownView.scaleX = 0.7f
        shownView.scaleY = 0.7f
        shownView.visibility = View.VISIBLE
        mAnimator2 = shownView.animate().alpha(1f).scaleX(1f).scaleY(1f)
        mAnimator2!!.setDuration(ANIMATE_TIME).setListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                mAnimator2 = null
            }
        }).start()
    }
}
