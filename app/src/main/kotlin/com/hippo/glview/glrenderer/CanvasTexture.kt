/*
 * Copyright (C) 2010 The Android Open Source Project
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

package com.hippo.glview.glrenderer

import android.graphics.Bitmap
import android.graphics.Canvas

abstract class CanvasTexture(width: Int, height: Int) : UploadedTexture() {
    init {
        setSize(width, height)
        setOpaque(false)
    }

    override fun onGetBitmap(): Bitmap {
        val bitmap = Bitmap.createBitmap(pixelWidth, pixelHeight, Bitmap.Config.ARGB_8888)
        onDraw(Canvas(bitmap), bitmap)
        return bitmap
    }

    override fun onFreeBitmap(bitmap: Bitmap) {
        if (!inFinalizer()) bitmap.recycle()
    }

    protected abstract fun onDraw(canvas: Canvas, backing: Bitmap)
}
