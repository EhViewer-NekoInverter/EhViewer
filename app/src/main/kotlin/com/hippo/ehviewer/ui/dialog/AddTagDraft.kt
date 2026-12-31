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
package com.hippo.ehviewer.ui.dialog

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.hippo.ehviewer.R
import com.hippo.ehviewer.ui.MainActivity
import com.hippo.ehviewer.ui.scene.GalleryDetailScene
import com.hippo.ehviewer.ui.scene.GalleryPreviewsScene
import com.hippo.yorozuya.LayoutUtils
import kotlin.math.abs

internal class AddTagDraft(
    private val activity: MainActivity,
    private val scene: GalleryDetailScene,
    private val galleryId: Long,
    private val onSubmit: (String) -> Unit,
) : DefaultLifecycleObserver {
    private val host = activity.findViewById<FrameLayout>(android.R.id.content)
    private val fragmentManager = activity.supportFragmentManager
    private val sceneCallbacks = object : FragmentManager.FragmentLifecycleCallbacks() {
        override fun onFragmentViewCreated(fm: FragmentManager, fragment: Fragment, view: View, savedInstanceState: Bundle?) {
            updateVisibility()
        }

        override fun onFragmentViewDestroyed(fm: FragmentManager, fragment: Fragment) {
            host.post { updateVisibility() }
        }
    }
    private var text = ""
    private var minimized = false
    private var hasBeenDragged = false
    private val margin = LayoutUtils.dpToPx(activity, 16f)
    private val initialTopOffset = LayoutUtils.dpToPx(activity, 32f)

    @SuppressLint("RtlHardcoded")
    private val button = (LayoutInflater.from(activity).inflate(R.layout.dialog_add_tag_fab, host, false) as FloatingActionButton).apply {
        layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.RIGHT).apply {
            setMargins(margin, margin, margin, margin)
        }
        isVisible = false
        setOnClickListener { open() }
        addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> clampPosition(translationX, translationY) }
    }
    private val onHostLayout = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
        clampPosition(button.translationX, button.translationY)
    }

    init {
        host.addView(button)
        host.addOnLayoutChangeListener(onHostLayout)
        fragmentManager.registerFragmentLifecycleCallbacks(sceneCallbacks, false)
        scene.lifecycle.addObserver(this)
        installDrag()
    }

    fun open() {
        minimized = false
        updateVisibility()
        showAddTagDialog(activity, scene, text, onMinimize = { draft ->
            text = draft
            minimized = true
            updateVisibility()
        }, onDiscard = { text = "" }, onSubmit = { tags ->
            text = ""
            onSubmit(tags)
        })
    }

    private fun updateVisibility() {
        val index = scene.stackIndex
        val topScene = activity.topScene
        val preview = topScene is GalleryPreviewsScene && topScene.stackIndex == index + 1 && topScene.galleryId == galleryId
        // The stack switches back to the detail scene before its view resumes.
        button.isVisible = minimized && index >= 0 && (topScene === scene || preview)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun installDrag() {
        val slop = ViewConfiguration.get(activity).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var startX = 0f
        var startY = 0f
        var dragging = false
        button.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    view.parent.requestDisallowInterceptTouchEvent(true)
                    downX = event.rawX
                    downY = event.rawY
                    startX = button.translationX
                    startY = button.translationY
                    dragging = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    dragging = dragging || abs(dx) > slop || abs(dy) > slop
                    if (dragging) {
                        hasBeenDragged = true
                        clampPosition(startX + dx, startY + dy)
                    }
                }
                MotionEvent.ACTION_UP -> if (!dragging) view.performClick()
                MotionEvent.ACTION_CANCEL -> Unit
                else -> return@setOnTouchListener false
            }
            true
        }
    }

    private fun clampPosition(x: Float, y: Float) {
        if (!button.isLaidOut) return
        val insets = ViewCompat.getRootWindowInsets(host)?.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
        val left = host.paddingLeft + (insets?.left ?: 0) + margin
        val top = host.paddingTop + (insets?.top ?: 0) + margin
        val right = host.width - host.paddingRight - (insets?.right ?: 0) - margin
        val bottom = host.height - host.paddingBottom - (insets?.bottom ?: 0) - margin
        button.translationX = x.coerceIn((left - button.left).toFloat(), (right - button.right).coerceAtLeast(left - button.left).toFloat())
        val desiredY = if (hasBeenDragged) y else (top + initialTopOffset - button.top).toFloat()
        button.translationY = desiredY.coerceIn((top - button.top).toFloat(), (bottom - button.bottom).coerceAtLeast(top - button.top).toFloat())
    }

    override fun onResume(owner: LifecycleOwner) = updateVisibility()

    override fun onPause(owner: LifecycleOwner) {
        host.post { updateVisibility() }
    }

    override fun onDestroy(owner: LifecycleOwner) {
        fragmentManager.unregisterFragmentLifecycleCallbacks(sceneCallbacks)
        host.removeOnLayoutChangeListener(onHostLayout)
        host.removeView(button)
    }
}
