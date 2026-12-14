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

import android.util.Log
import java.io.BufferedReader
import java.io.FileReader
import java.io.IOException
import java.util.regex.Pattern

object OSUtils {
    private val memInfoPattern = Pattern.compile("^([a-zA-Z]*):[ \t]*([0-9]*)[ \t]kB")
    private var totalMem = Long.MIN_VALUE
    val appAllocatedMemory: Long
        get() = Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() }

    val appMaxMemory: Long
        get() = Runtime.getRuntime().maxMemory()

    val totalMemory: Long
        get() {
            if (totalMem != Long.MIN_VALUE) return totalMem
            try {
                BufferedReader(FileReader("/proc/meminfo"), 64).use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        val matcher = memInfoPattern.matcher(line)
                        if (matcher.find() && matcher.group(1) == "MemTotal") {
                            var mem = matcher.group(2)?.toLongOrNull() ?: -1L
                            if (mem != -1L) mem *= 1024
                            totalMem = mem
                            break
                        }
                    }
                }
            } catch (e: IOException) {
                Log.e("OSUtils", "Error getting total memory", e)
            }
            if (totalMem == Long.MIN_VALUE) totalMem = -1L
            return totalMem
        }
}
