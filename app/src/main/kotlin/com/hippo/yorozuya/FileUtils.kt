/*
 * Copyright (C) 2015 Hippo Seven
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

import java.io.File
import java.util.Locale
import kotlin.math.ln
import kotlin.math.pow

object FileUtils {
    private val forbiddenFilenameCharacters = charArrayOf('\\', '/', ':', '*', '?', '"', '<', '>', '|')
    fun ensureFile(file: File?): Boolean = file != null && (!file.exists() || file.isFile)
    fun ensureDirectory(file: File?): Boolean = file != null && if (file.exists()) file.isDirectory else file.mkdirs()
    fun humanReadableByteCount(bytes: Long, si: Boolean): String {
        val unit = if (si) 1000 else 1024
        if (bytes < unit) return "$bytes B"
        val exp = (ln(bytes.toDouble()) / ln(unit.toDouble())).toInt()
        val prefix = (if (si) "kMGTPE" else "KMGTPE")[exp - 1] + if (si) "" else "i"
        return String.format(Locale.US, "%.1f %sB", bytes / unit.toDouble().pow(exp), prefix)
    }
    fun delete(file: File?): Boolean = file?.deleteRecursively() == true
    fun deleteContent(file: File?): Boolean {
        if (file == null) return false
        return file.listFiles()?.all(File::deleteRecursively) != false
    }
    fun sanitizeFilename(filename: String): String {
        var sanitized = filename.filterNot(forbiddenFilenameCharacters::contains)
        var byteCount = 0
        var length = 0
        while (length < sanitized.length) {
            val ch = sanitized[length]
            when {
                ch <= '\u007f' -> byteCount++
                ch <= '\u07ff' -> byteCount += 2
                Character.isHighSurrogate(ch) -> {
                    byteCount += 4
                    length++
                }
                else -> byteCount += 3
            }
            if (byteCount > 255) {
                sanitized = sanitized.substring(0, length)
                break
            }
            length++
        }
        return sanitized.trim()
    }
    fun extensionOf(filename: String?): String? {
        if (filename == null) return null
        val index = filename.lastIndexOf('.')
        return if (index != -1) filename.substring(index + 1) else null
    }
    fun nameWithoutExtension(filename: String?): String? {
        if (filename == null) return null
        val index = filename.lastIndexOf('.')
        if (index == -1) return filename
        return filename.substring(0, index).takeUnless { it.isEmpty() }
    }
    fun createTempFile(parent: File?, extension: String?): File? {
        if (parent == null) return null
        val now = System.currentTimeMillis()
        for (i in 0 until 100) {
            val filename = (now + i).toString() + if (extension != null) ".$extension" else ""
            val file = File(parent, filename)
            if (!file.exists()) return file
        }
        return null
    }
}
