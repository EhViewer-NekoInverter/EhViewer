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
import java.io.PrintWriter
import java.lang.reflect.Array as ReflectArray
import java.lang.reflect.Modifier

object ObjectUtils {
    @JvmStatic
    fun equal(a: Any?, b: Any?): Boolean = a == b

    @JvmStatic
    fun toString(value: Any?): String = value?.toString() ?: "null"

    @JvmStatic
    @JvmOverloads
    fun dump(value: Any?, writer: PrintWriter, prefix: String = "", skipFirstPrefix: Boolean = false) {
        when {
            value == null -> {
                if (!skipFirstPrefix) writer.write(prefix)
                writer.write("null\n")
            }
            value.javaClass.isArray || value is List<*> || value is Set<*> || value is Map<*, *> -> {
                writeClass(value, writer, if (skipFirstPrefix) "" else prefix)
                val childPrefix = "$prefix    "
                writer.write("$childPrefix[\n")
                when {
                    value.javaClass.isArray -> {
                        for (i in 0 until ReflectArray.getLength(value)) {
                            dump(ReflectArray.get(value, i), writer, childPrefix)
                        }
                    }
                    value is List<*> -> value.forEach { dump(it, writer, childPrefix) }
                    value is Set<*> -> value.forEach { dump(it, writer, childPrefix) }
                    value is Map<*, *> -> {
                        for (key in value.keys) {
                            writer.write(childPrefix)
                            writer.write(key!!.toString())
                            writer.write(": ")
                            dump(value[key], writer, childPrefix, true)
                        }
                    }
                }
                writer.write("$childPrefix]\n")
            }
            value is Boolean || value is Byte || value is Char || value is Short || value is Int ||
                value is Long || value is Float || value is Double || value is String -> {
                if (!skipFirstPrefix) writer.write(prefix)
                writer.write(value.toString())
                writer.write('\n'.code)
            }
            else -> {
                writeClass(value, writer, if (skipFirstPrefix) "" else prefix)
                val childPrefix = "$prefix    "
                for (field in value.javaClass.declaredFields) {
                    if (Modifier.isStatic(field.modifiers)) continue
                    field.isAccessible = true
                    try {
                        val fieldValue = field.get(value)
                        writer.write(childPrefix)
                        writer.write(field.name)
                        writer.write(": ")
                        dump(fieldValue, writer, childPrefix, true)
                    } catch (e: IllegalAccessException) {
                        Log.e("ObjectUtils", "Unable to inspect field ${field.name}", e)
                    }
                }
            }
        }
    }

    private fun writeClass(value: Any, writer: PrintWriter, prefix: String) {
        writer.write(prefix)
        writer.write(value.javaClass.name)
        writer.write('\n'.code)
    }
}
