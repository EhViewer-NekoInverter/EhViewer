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
package com.hippo.ehviewer.ui.reader

import com.hippo.glgallery.GalleryProvider
import com.hippo.unifile.UniFile

abstract class GalleryProvider2 : GalleryProvider() {
    /** The page to start reading from; providers that don't remember it start from the first page. */
    open suspend fun awaitStartPage(): Int = 0

    open suspend fun putStartPage(page: Int) {}

    /** File name for the page without extension. */
    abstract fun getImageFilename(index: Int): String

    /** File name for the page including its extension. */
    abstract fun getImageFilenameWithExtension(index: Int): String

    /** The extension of the original image without dot, if the provider offers one, and it can be found out. */
    open suspend fun getOriginalExtension(index: Int): String? = null

    abstract fun save(index: Int, file: UniFile): Boolean

    /** Saves the page as [filename] without extension into [dir]. */
    abstract fun save(index: Int, dir: UniFile, filename: String): UniFile?
}
