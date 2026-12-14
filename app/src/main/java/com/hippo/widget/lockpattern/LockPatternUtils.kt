/*
 * Copyright (C) 2007 The Android Open Source Project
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

package com.hippo.widget.lockpattern

import java.nio.charset.Charset

object LockPatternUtils {
    @JvmStatic
    fun stringToPattern(string: String): List<LockPatternView.Cell> = string.toByteArray(Charset.defaultCharset()).map { byte -> LockPatternView.Cell.of(byte / 3, byte % 3) }

    @JvmStatic
    fun patternToString(pattern: List<LockPatternView.Cell>?): String {
        if (pattern == null) return ""
        val bytes = ByteArray(pattern.size) { i -> (pattern[i].getRow() * 3 + pattern[i].getColumn()).toByte() }
        return String(bytes, Charset.defaultCharset())
    }
}
