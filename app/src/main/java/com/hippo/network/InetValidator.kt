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
package com.hippo.network

object InetValidator {
    private val IPV4_PATTERN = Regex("""^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$""")

    fun isValidInet4Address(inet4Address: String?): Boolean {
        val segments = IPV4_PATTERN.matchEntire(inet4Address.orEmpty())?.groupValues?.drop(1)
            ?: return false

        return segments.all { segment ->
            segment.toIntOrNull() in 0..255 &&
                (segment.length == 1 || !segment.startsWith('0'))
        }
    }

    fun isValidInetPort(inetPort: Int): Boolean = inetPort in 0..65535
}
