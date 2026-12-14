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

import android.text.Spannable
import android.text.SpannableString
import android.text.style.URLSpan

object TextUrl {
    private val urlPattern =
        Regex("""(http|https)://[a-z0-9A-Z%-]+(\.[a-z0-9A-Z%-]+)+(:\d{1,5})?(/[a-zA-Z0-9-_~:#@!&',;=%/*.?+$\[\]()]+)?/?""")

    fun handleTextUrl(content: CharSequence): CharSequence {
        var spannable: Spannable? = null
        for (match in urlPattern.findAll(content)) {
            val text = spannable ?: (content as? Spannable ?: SpannableString(content)).also { spannable = it }
            val start = match.range.first
            val end = match.range.last + 1
            if (text.getSpans(start, end, URLSpan::class.java).isNotEmpty()) continue
            text.setSpan(URLSpan(match.value), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return spannable ?: content
    }
}
