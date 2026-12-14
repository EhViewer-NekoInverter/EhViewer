/*
 * Copyright (C) 2014 The Android Open Source Project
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

package com.hippo.widget

internal object DateUtils {
    const val QUOTE = '\''
    const val SECONDS = 's'

    @JvmStatic
    fun hasSeconds(inFormat: CharSequence?): Boolean = hasDesignator(inFormat, SECONDS)

    @JvmStatic
    fun hasDesignator(inFormat: CharSequence?, designator: Char): Boolean {
        if (inFormat == null) return false
        var index = 0
        while (index < inFormat.length) {
            val char = inFormat[index]
            if (char == designator && char != QUOTE) return true
            index += if (char == QUOTE) skipQuotedText(inFormat, index) else 1
        }
        return false
    }

    private fun skipQuotedText(text: CharSequence, start: Int): Int {
        if (start + 1 < text.length && text[start + 1] == QUOTE) return 2
        var count = 1
        var index = start + 1
        while (index < text.length) {
            if (text[index] == QUOTE) {
                count++
                if (index + 1 < text.length && text[index + 1] == QUOTE) {
                    index++
                } else {
                    break
                }
            } else {
                index++
                count++
            }
        }
        return count
    }
}
