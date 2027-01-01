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

package com.hippo.ehviewer.widget

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.util.AttributeSet
import android.util.Log
import android.view.ContentInfo
import android.view.KeyEvent
import android.view.MotionEvent
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.annotation.RequiresApi
import androidx.appcompat.widget.AppCompatEditText
import com.hippo.util.ExceptionUtils
import com.hippo.util.isAtLeastT

class SearchEditText : AppCompatEditText {
    private var listener: SearchEditTextListener? = null

    constructor(context: Context) : super(context)
    constructor(context: Context, attrs: AttributeSet?) : super(context, attrs)
    constructor(context: Context, attrs: AttributeSet?, defStyleAttr: Int) : super(context, attrs, defStyleAttr)

    fun setSearchEditTextListener(listener: SearchEditTextListener?) {
        this.listener = listener
    }

    private var unregisterBack: (() -> Unit)? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateBackCallback(isFocused)
    }

    override fun onDetachedFromWindow() {
        updateBackCallback(false)
        super.onDetachedFromWindow()
    }

    override fun onFocusChanged(focused: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(focused, direction, previouslyFocusedRect)
        updateBackCallback(focused)
    }

    private fun updateBackCallback(focused: Boolean) {
        if (!isAtLeastT) return
        unregisterBack?.invoke()
        unregisterBack = null
        if (!focused || !isAttachedToWindow) return
        // Close suggestions and the IME together, as onKeyPreIme did before Android 13.
        val dispatcher = findOnBackInvokedDispatcher() ?: return
        val callback = OnBackInvokedCallback { listener?.onSearchBack() }
        dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY, callback)
        unregisterBack = { dispatcher.unregisterOnBackInvokedCallback(callback) }
    }

    override fun onKeyPreIme(keyCode: Int, event: KeyEvent): Boolean {
        if (!isAtLeastT && keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                keyDispatcherState?.startTracking(event, this)
                return true
            } else if (event.action == KeyEvent.ACTION_UP) {
                keyDispatcherState?.handleUpEvent(event)
                if (event.isTracking && !event.isCanceled) {
                    listener?.let {
                        it.onSearchBack()
                        return true
                    }
                }
            }
        }
        return super.onKeyPreIme(keyCode, event)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_UP) listener?.onClick()
        return try {
            super.onTouchEvent(event)
        } catch (t: Throwable) {
            ExceptionUtils.throwIfFatal(t)
            Log.w("SearchEditText", "Unable to handle touch event", t)
            false
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    override fun onReceiveContent(payload: ContentInfo): ContentInfo? {
        val clip = payload.clip
        if (clip.itemCount == 1) listener?.onReceiveContent(clip.getItemAt(0).uri)
        return super.onReceiveContent(payload)
    }

    interface SearchEditTextListener {
        fun onClick()

        fun onSearchBack()

        fun onReceiveContent(uri: Uri?)
    }
}
