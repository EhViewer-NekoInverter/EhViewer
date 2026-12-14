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

import android.graphics.RectF

internal object TextureCoordinates {
    @JvmStatic
    fun convertCoordinate(source: RectF, target: RectF, texture: BasicTexture) {
        val width = texture.getWidth()
        val height = texture.getHeight()
        val textureWidth = texture.getTextureWidth()
        val textureHeight = texture.getTextureHeight()
        source.left /= textureWidth
        source.right /= textureWidth
        source.top /= textureHeight
        source.bottom /= textureHeight

        val xBound = width.toFloat() / textureWidth
        if (source.right > xBound) {
            target.right = target.left + target.width() * (xBound - source.left) / source.width()
            source.right = xBound
        }
        val yBound = height.toFloat() / textureHeight
        if (source.bottom > yBound) {
            target.bottom = target.top + target.height() * (yBound - source.top) / source.height()
            source.bottom = yBound
        }
    }
}
