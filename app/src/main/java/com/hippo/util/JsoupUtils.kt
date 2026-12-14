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

package com.hippo.util

import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

object JsoupUtils {
    @JvmStatic
    fun getElementByClass(doc: Document, className: String): Element? = doc.getElementsByClass(className).firstOrNull()

    @JvmStatic
    fun getElementByClass(element: Element, className: String): Element? = element.getElementsByClass(className).firstOrNull()

    @JvmStatic
    fun getElementByTag(element: Element, tagName: String): Element? = element.getElementsByTag(tagName).firstOrNull()
}
