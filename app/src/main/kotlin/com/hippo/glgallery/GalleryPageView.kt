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

open class GalleryPageView(
    pageTextTexture: ImageMovableTextTexture?,
    progressColor: Int,
    progressBgColor: Int,
    progressSize: Int,
    private val minHeight: Int,
    infoInterval: Int,
) : GLFrameLayout() {
    private val image = ImageView()
    private val info = GLLinearLayout()
    private val page = GLImageMovableTextView()
    private val error = GLTextureView()
    private val progress = GLProgressView()
    private var index = INVALID_INDEX
    private var onLoadedListener: OnLoadedListener? = null
    private var pagePosition = 0
    private var errorText: String? = null
    private var errorGalleryView: GalleryView? = null

    fun interface OnLoadedListener {
        fun onLoaded(page: GalleryPageView)
    }

    init {
        addComponent(image, GravityLayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        info.orientation = GLLinearLayout.VERTICAL
        info.interval = infoInterval
        addComponent(
            info,
            GravityLayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.CENTER
            },
        )
        page.textTexture = pageTextTexture
        info.addComponent(page, infoLayoutParams())
        info.addComponent(error, infoLayoutParams())
        progress.backgroundColor = progressBgColor
        progress.color = progressColor
        progress.minimumWidth = progressSize
        progress.minimumHeight = progressSize
        info.addComponent(progress, infoLayoutParams())
    }

    private fun infoLayoutParams() = GLLinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
        gravity = Gravity.CENTER_HORIZONTAL
    }

    open fun addOnLoadedListener(listener: OnLoadedListener?) {
        onLoadedListener = listener
    }

    open fun removeOnLoadedListener(listener: OnLoadedListener?) {
        if (onLoadedListener === listener) onLoadedListener = null
    }

    override val suggestedMinimumHeight: Int get() = if (image.visibility == VISIBLE) 0 else minHeight

    open fun getIndex(): Int = index

    open fun setIndex(index: Int) {
        this.index = index
    }

    open fun showImage() {
        image.visibility = VISIBLE
        info.visibility = GONE
    }

    open fun showInfo() {
        image.visibility = INVISIBLE
        info.visibility = VISIBLE
    }

    open fun setImage(imageTexture: ImageTexture?) {
        image.getImageTexture()?.let {
            image.setImageTexture(null)
            it.recycle()
        }
        if (imageTexture != null) {
            image.setImageTexture(imageTexture)
            onLoadedListener?.onLoaded(this)
        }
    }

    open fun setPage(page: Int) {
        this.page.visibility = VISIBLE
        this.page.text = page.toString()
    }

    open fun setProgress(progress: Float) {
        when (progress) {
            PROGRESS_GONE -> this.progress.visibility = GONE
            PROGRESS_INDETERMINATE -> {
                this.progress.visibility = VISIBLE
                this.progress.isIndeterminate = true
            }
            else -> {
                this.progress.visibility = VISIBLE
                this.progress.isIndeterminate = false
                this.progress.progress = progress
            }
        }
    }

    open fun setError(error: String?, galleryView: GalleryView?) {
        this.error.texture?.let {
            this.error.texture = null
            if (it is BasicTexture) it.recycle()
        }
        errorText = error
        errorGalleryView = galleryView
        if (error == null) {
            this.error.visibility = GONE
        } else {
            this.error.visibility = VISIBLE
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
        galleryView.bindErrorView(this.error, error, galleryView.width / slots)
    }

    @JvmName("getImageView")
    internal fun getImageView(): ImageView = image

    open fun isLoaded(): Boolean = image.visibility == VISIBLE

    open fun isError(): Boolean = error.visibility == VISIBLE

    open fun setPagePosition(position: Int) {
        if (pagePosition != position) {
            pagePosition = position
            if (errorText != null) bindError()
            requestLayout()
        }
    }

    override fun onLayout(changeSize: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changeSize, left, top, right, bottom)
        if (pagePosition != 0) {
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
    }

    open fun isUnderInfo(x: Float, y: Float): Boolean = info.bounds.contains(x.toInt(), y.toInt())

    companion object {
        const val INVALID_INDEX = -1
        const val PROGRESS_GONE = -1f
        const val PROGRESS_INDETERMINATE = -2f
    }
}
