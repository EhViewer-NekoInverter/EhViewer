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

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream

object IOUtils {
    private const val DEFAULT_BUFFER_SIZE = 4 * 1024

    @JvmStatic
    fun closeQuietly(closeable: Closeable?) {
        try {
            closeable?.close()
        } catch (_: IOException) {
            // This method is explicitly intended to ignore close failures.
        }
    }

    @JvmStatic
    @Throws(IOException::class)
    fun copy(input: InputStream, output: OutputStream?): Long {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var count = 0L
        while (true) {
            val n = input.read(buffer)
            if (n == -1) return count
            output!!.write(buffer, 0, n)
            count += n
        }
    }

    @JvmStatic
    @Throws(IOException::class)
    fun readAsciiLine(input: InputStream): String {
        val result = StringBuilder(80)
        while (true) {
            val c = input.read()
            if (c == -1) throw EOFException()
            if (c == '\n'.code) break
            result.append(c.toChar())
        }
        if (result.isNotEmpty() && result.last() == '\r') {
            result.setLength(result.length - 1)
        }
        return result.toString()
    }

    @JvmStatic
    @Throws(IOException::class)
    fun readString(input: InputStream, encoding: String): String {
        val reader = InputStreamReader(input, encoding)
        val result = StringBuilder()
        val buffer = CharArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val n = reader.read(buffer)
            if (n == -1) return result.toString()
            result.append(buffer, 0, n)
        }
    }

    @JvmStatic
    @Throws(IOException::class)
    fun getAllByte(input: InputStream): ByteArray {
        val output = ByteArrayOutputStream()
        copy(input, output)
        return output.toByteArray()
    }
}
