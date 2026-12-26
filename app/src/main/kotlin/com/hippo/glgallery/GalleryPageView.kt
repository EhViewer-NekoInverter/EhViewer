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

package com.hippo.glgallery

import com.hippo.glview.glrenderer.BasicTexture
import com.hippo.glview.image.GLImageMovableTextView
import com.hippo.glview.image.ImageMovableTextTexture
import com.hippo.glview.image.ImageTexture
import com.hippo.glview.view.Gravity
import com.hippo.glview.widget.GLFrameLayout
import com.hippo.glview.widget.GLLinearLayout
import com.hippo.glview.widget.GLProgressView
import com.hippo.glview.widget.GLTextureView

/** What the info area of a page shows besides its number. */
sealed interface PageProgress {
    data object Gone : PageProgress
    data object Indeterminate : PageProgress
    data class Percent(val value: Float) : PageProgress
}

class GalleryPageView(
    pageTextTexture: ImageMovableTextTexture?,
    progressColor: Int,
    progressBgColor: Int,
    progressSize: Int,
    private val minHeight: Int,
    infoInterval: Int,
) : GLFrameLayout() {
    internal val imageView = ImageView()
    private val info = GLLinearLayout()
    private val pageNumber = GLImageMovableTextView()
    private val errorView = GLTextureView()
    private val progressView = GLProgressView()
    private var errorText: String? = null
    private var errorGalleryView: GalleryView? = null
    var onLoadedListener: OnLoadedListener? = null
    var index = INVALID_INDEX

    /** 0 when the page fills the viewport, otherwise the slot it takes in a double page layout. */
    var pagePosition = 0
        set(value) {
            if (field == value) return
            field = value
            if (errorText != null) bindError()
            requestLayout()
        }

    val isLoaded get() = imageView.visibility == VISIBLE
    val isError get() = errorView.visibility == VISIBLE

    override val suggestedMinimumHeight: Int get() = if (imageView.visibility == VISIBLE) 0 else minHeight

    fun interface OnLoadedListener {
        fun onLoaded(page: GalleryPageView)
    }

    init {
        addComponent(imageView, GravityLayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        info.orientation = GLLinearLayout.VERTICAL
        info.interval = infoInterval
        addComponent(
            info,
            GravityLayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.CENTER
            },
        )
        pageNumber.textTexture = pageTextTexture
        info.addComponent(pageNumber, infoLayoutParams())
        info.addComponent(errorView, infoLayoutParams())
        progressView.backgroundColor = progressBgColor
        progressView.color = progressColor
        progressView.minimumWidth = progressSize
        progressView.minimumHeight = progressSize
        info.addComponent(progressView, infoLayoutParams())
    }

    private fun infoLayoutParams() = GLLinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
        gravity = Gravity.CENTER_HORIZONTAL
    }

    fun showImage() {
        imageView.visibility = VISIBLE
        info.visibility = GONE
    }

    fun showInfo() {
        imageView.visibility = INVISIBLE
        info.visibility = VISIBLE
    }

    fun setImage(imageTexture: ImageTexture?) {
        imageView.imageTexture?.let {
            imageView.imageTexture = null
            it.recycle()
        }
        if (imageTexture != null) {
            imageView.imageTexture = imageTexture
            onLoadedListener?.onLoaded(this)
        }
    }

    fun setPage(page: Int) {
        pageNumber.visibility = VISIBLE
        pageNumber.text = page.toString()
    }

    fun setProgress(progress: PageProgress) {
        when (progress) {
            PageProgress.Gone -> progressView.visibility = GONE
            PageProgress.Indeterminate -> {
                progressView.visibility = VISIBLE
                progressView.isIndeterminate = true
            }
            is PageProgress.Percent -> {
                progressView.visibility = VISIBLE
                progressView.isIndeterminate = false
                progressView.progress = progress.value
            }
        }
    }

    fun setError(error: String?, galleryView: GalleryView?) {
        errorView.texture?.let {
            errorView.texture = null
            if (it is BasicTexture) it.recycle()
        }
        errorText = error
        errorGalleryView = galleryView
        if (error == null) {
            errorView.visibility = GONE
        } else {
            errorView.visibility = VISIBLE
            bindError()
        }
    }

    /** The error text is wrapped to the width of the area this page occupies. */
    private fun bindError() {
        val galleryView = errorGalleryView ?: return
        val error = errorText ?: return
        val slots = when (pagePosition) {
            0 -> 1
            1, 2 -> 2
            else -> 4
        }
        galleryView.bindErrorView(errorView, error, galleryView.width / slots)
    }

    override fun onLayout(changeSize: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changeSize, left, top, right, bottom)
        if (pagePosition == 0) return
        val width = right - left
        val centerX = when (pagePosition) {
            1 -> width / 4
            2 -> width * 3 / 4
            3 -> width / 8
            else -> width * 7 / 8
        }
        val infoWidth = info.width
        val infoHeight = info.height
        val centerY = (bottom - top) / 2
        info.layout(centerX - infoWidth / 2, centerY - infoHeight / 2, centerX + infoWidth / 2, centerY + infoHeight / 2)
    }

    fun isUnderInfo(x: Float, y: Float): Boolean = info.bounds.contains(x.toInt(), y.toInt())

    companion object {
        const val INVALID_INDEX = -1
    }
}
