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
package com.hippo.ehviewer.widget

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Parcel
import android.os.Parcelable
import android.util.AttributeSet
import android.view.AbsSavedState
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.core.view.isVisible
import com.hippo.ehviewer.R
import com.hippo.ehviewer.client.data.ListUrlBuilder
import com.hippo.ehviewer.client.exception.EhException
import com.hippo.unifile.UniFile
import com.hippo.unifile.openInputStream
import com.hippo.unifile.sha1
import java.io.FileInputStream

class ImageSearchLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : LinearLayout(context, attrs, defStyleAttr) {
    private val preview: ImageView
    private val selectImage: View
    private var helper: Helper? = null
    private var imageUri: Uri? = null

    init {
        orientation = VERTICAL
        dividerDrawable = ContextCompat.getDrawable(context, R.drawable.spacer_keyline)
        showDividers = SHOW_DIVIDER_MIDDLE
        clipChildren = false
        clipToPadding = false
        LayoutInflater.from(context).inflate(R.layout.widget_image_search, this)
        preview = findViewById(R.id.preview)
        selectImage = findViewById<View>(R.id.select_image).apply {
            setOnClickListener { helper?.onSelectImage() }
        }
    }

    fun setHelper(helper: Helper?) {
        this.helper = helper
    }

    fun setImageUri(imageUri: Uri?) {
        imageUri ?: return
        UniFile.fromUri(context, imageUri)?.openInputStream().use {
            val bitmap = BitmapFactory.decodeStream(it) ?: return
            this.imageUri = imageUri
            preview.setImageBitmap(bitmap)
            preview.isVisible = true
        }
    }

    private fun setImagePath(imagePath: String?) {
        imagePath ?: return
        FileInputStream(imagePath).use {
            val bitmap = BitmapFactory.decodeStream(it) ?: return
            imageUri = imagePath.toUri()
            preview.setImageBitmap(bitmap)
            preview.isVisible = true
        }
    }

    fun formatListUrlBuilder(builder: ListUrlBuilder) {
        val uri = imageUri ?: throw EhException(context.getString(R.string.select_image_first))
        UniFile.fromUri(context, uri)?.sha1()?.let {
            builder.hash = it
        }
    }

    override fun onSaveInstanceState(): Parcelable = SavedState(super.onSaveInstanceState()).apply {
        imagePath = imageUri?.toString()
    }

    override fun onRestoreInstanceState(state: Parcelable) {
        val ss = state as SavedState
        super.onRestoreInstanceState(ss.superState)
        setImagePath(ss.imagePath)
    }

    interface Helper {
        fun onSelectImage()
    }

    private class SavedState : AbsSavedState {
        var imagePath: String? = null

        /**
         * Constructor called from [ImageSearchLayout.onSaveInstanceState]
         */
        constructor(superState: Parcelable?) : super(superState)

        /**
         * Constructor called from [.CREATOR]
         */
        private constructor(source: Parcel) : super(source) {
            imagePath = source.readString()
        }

        override fun writeToParcel(out: Parcel, flags: Int) {
            super.writeToParcel(out, flags)
            out.writeString(imagePath)
        }

        override fun describeContents(): Int = 0

        companion object CREATOR : Parcelable.Creator<SavedState> {
            override fun createFromParcel(`in`: Parcel): SavedState = SavedState(`in`)

            override fun newArray(size: Int): Array<SavedState?> = arrayOfNulls(size)
        }
    }
}
