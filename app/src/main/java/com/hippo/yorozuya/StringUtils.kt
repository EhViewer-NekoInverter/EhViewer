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

package com.hippo.yorozuya

import java.util.Arrays
import org.jsoup.helper.Validate
import org.jsoup.parser.Parser

object StringUtils {
    @JvmField
    val EMPTY_STRING_ARRAY = emptyArray<String>()

    @JvmField
    val WHITE_SPACE_ARRAY = charArrayOf('\t', ' ', '\u00a0', '\u3000')

    @JvmStatic
    fun unescapeXml(str: String?): String {
        Validate.notNull(str)
        return Parser.unescapeEntities(str!!, true)
    }

    @JvmStatic
    @JvmOverloads
    fun replace(text: String?, searchString: String?, replacement: String?, max: Int = -1): String? {
        if (text.isNullOrEmpty() || searchString.isNullOrEmpty() || replacement == null || max == 0) return text
        var start = 0
        var end = text.indexOf(searchString, start)
        if (end < 0) return text
        val increase = Math.max(replacement.length - searchString.length, 0) *
            if (max < 0) 16 else Math.min(max, 64)
        val result = StringBuilder(text.length + increase)
        var remaining = max
        while (end >= 0) {
            result.append(text.substring(start, end)).append(replacement)
            start = end + searchString.length
            if (--remaining == 0) break
            end = text.indexOf(searchString, start)
        }
        return result.append(text.substring(start)).toString()
    }

    @JvmStatic
    fun endsWith(string: String, suffixes: Array<out String>): Boolean = suffixes.any { string.endsWith(it) }

    @JvmStatic
    fun split(str: String?, separatorChar: Char): Array<String>? {
        if (str == null) return null
        if (str.isEmpty()) return EMPTY_STRING_ARRAY
        val result = mutableListOf<String>()
        var start = 0
        var match = false
        for (i in str.indices) {
            if (str[i] == separatorChar) {
                if (match) result.add(str.substring(start, i))
                match = false
                start = i + 1
            } else {
                match = true
            }
        }
        if (match) result.add(str.substring(start))
        return result.toTypedArray()
    }

    @JvmStatic
    fun avoidNull(value: String?): String = value ?: ""

    @JvmStatic
    fun avoidNull(value: String?, defaultValue: String?): String? = value ?: defaultValue

    @JvmStatic
    fun isAllDigit(str: String?): Boolean = !str.isNullOrEmpty() && str.all { it in '0'..'9' }

    @JvmStatic
    fun length(str: String?): Int = str?.length ?: 0

    @JvmStatic
    fun equals(str1: String?, str2: String?): Boolean = if (str1.isNullOrEmpty()) str2.isNullOrEmpty() else str1 == str2

    @JvmStatic
    fun ordinalIndexOf(str: String?, c: Char, n: Int): Int {
        if (str == null || n < 0) return -1
        var pos = -1
        var remaining = n
        do {
            pos = str.indexOf(c, pos + 1)
        } while (remaining-- > 0 && pos != -1)
        return pos
    }

    @JvmStatic
    fun trim(str: String?): String? = trim(str, WHITE_SPACE_ARRAY)

    @JvmStatic
    @JvmName("trimNonNull")
    fun trim(str: String): String = trim(str, WHITE_SPACE_ARRAY)!!

    @JvmStatic
    fun trim(str: String?, excluded: CharArray): String? {
        if (str == null) return null
        var start = 0
        val last = str.length - 1
        var end = last
        while (start <= end && Arrays.binarySearch(excluded, str[start]) >= 0) start++
        while (end >= start && Arrays.binarySearch(excluded, str[end]) >= 0) end--
        return if (start == 0 && end == last) str else str.substring(start, end + 1)
    }

    @JvmStatic
    fun remove(str: String?, removed: CharArray?): String? {
        if (str.isNullOrEmpty() || removed == null || removed.isEmpty()) return str
        val chars = str.toCharArray()
        var pos = 0
        for (ch in chars) {
            if (!Utilities.contain(removed, ch)) chars[pos++] = ch
        }
        return String(chars, 0, pos)
    }
}
