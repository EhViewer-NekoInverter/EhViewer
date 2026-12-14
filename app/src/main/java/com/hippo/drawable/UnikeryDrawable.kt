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
package com.hippo.drawable

import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import coil3.Image
import coil3.asDrawable
import coil3.imageLoader
import coil3.request.Disposable
import coil3.request.ImageRequest
import com.hippo.widget.ObservedTextView

class UnikeryDrawable(private val textView: ObservedTextView) :
    WrapDrawable(),
    ObservedTextView.OnWindowAttachListener {
    private var imageUrl: String? = null
    private var task: Disposable? = null

    init {
        textView.setOnWindowAttachListener(this)
    }

    override fun onAttachedToWindow() {
        load(imageUrl)
    }

    override fun onDetachedFromWindow() {
        task?.takeUnless { it.isDisposed }?.dispose()
        task = null
        clearDrawable()
    }

    fun load(url: String?) {
        if (url != null) {
            imageUrl = url
            val request =
                ImageRequest.Builder(textView.context).data(url)
                    .memoryCacheKey(url)
                    .diskCacheKey(url)
                    .target(onSuccess = ::onGetValue)
                    .build()
            task = textView.context.imageLoader.enqueue(request)
        }
    }

    private fun clearDrawable() {
        drawable = null
    }

    override var drawable: Drawable?
        get() = super.drawable
        set(newDrawable) {
            // Remove old callback
            val oldDrawable = drawable
            oldDrawable?.callback = null
            super.drawable = newDrawable
            newDrawable?.callback = textView
            updateBounds()
            if (newDrawable != null) {
                invalidateSelf()
            }
        }

    override fun invalidateSelf() {
        val cs = textView.text
        textView.text = cs
    }

    private fun onGetValue(image: Image) {
        clearDrawable()
        drawable = image.asDrawable(textView.resources)
        (drawable as? Animatable)?.start()
    }
}
