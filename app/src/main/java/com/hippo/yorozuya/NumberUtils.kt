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

object NumberUtils {
    fun isNonZero(integer: Int): Boolean = integer != 0
    fun toInt(bool: Boolean): Int = if (bool) 1 else 0
    fun parseIntOr(str: String?, defaultValue: Int): Int = str?.toIntOrNull() ?: defaultValue
    fun parseLongOr(str: String?, defaultValue: Long): Long = str?.toLongOrNull() ?: defaultValue
    fun parseFloatOr(str: String?, defaultValue: Float): Float = str?.toFloatOrNull() ?: defaultValue
}
