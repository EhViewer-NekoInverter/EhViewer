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

import android.util.Log
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale

object FileUtils {
    private val forbiddenFilenameCharacters = charArrayOf('\\', '/', ':', '*', '?', '"', '<', '>', '|')

    @JvmStatic
    fun ensureFile(file: File?): Boolean = file != null && (!file.exists() || file.isFile)

    @JvmStatic
    fun ensureDirectory(file: File?): Boolean = file != null && if (file.exists()) file.isDirectory else file.mkdirs()

    @JvmStatic
    fun humanReadableByteCount(bytes: Long, si: Boolean): String {
        val unit = if (si) 1000 else 1024
        if (bytes < unit) return "$bytes B"
        val exp = (Math.log(bytes.toDouble()) / Math.log(unit.toDouble())).toInt()
        val prefix = (if (si) "kMGTPE" else "KMGTPE")[exp - 1] + if (si) "" else "i"
        return String.format(Locale.US, "%.1f %sB", bytes / Math.pow(unit.toDouble(), exp.toDouble()), prefix)
    }

    @JvmStatic
    fun delete(file: File?): Boolean {
        if (file == null) return false
        var success = true
        file.listFiles()?.forEach { success = delete(it) and success }
        return file.delete() and success
    }

    @JvmStatic
    fun deleteContent(file: File?): Boolean {
        if (file == null) return false
        var success = true
        file.listFiles()?.forEach { success = delete(it) and success }
        return success
    }

    @JvmStatic
    fun read(file: File?): String? {
        if (file == null) return null
        return try {
            FileInputStream(file).use { IOUtils.readString(it, "utf-8") }
        } catch (e: IOException) {
            Log.e("FileUtils", "Error reading file", e)
            null
        }
    }

    @JvmStatic
    fun write(file: File?, str: String?): Boolean {
        if (file == null) return false
        if (str == null) return true
        return try {
            FileOutputStream(file).use { it.write(str.toByteArray(Charsets.UTF_8)) }
            true
        } catch (e: IOException) {
            Log.e("FileUtils", "Error writing file", e)
            false
        }
    }

    @JvmStatic
    fun sanitizeFilename(filename: String): String {
        var sanitized = StringUtils.remove(filename, forbiddenFilenameCharacters)!!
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
        return StringUtils.trim(sanitized)
    }

    @JvmStatic
    fun getExtensionFromFilename(filename: String?): String? {
        if (filename == null) return null
        val index = filename.lastIndexOf('.')
        return if (index != -1) filename.substring(index + 1) else null
    }

    @JvmStatic
    fun getNameFromFilename(filename: String?): String? {
        if (filename == null) return null
        val index = filename.lastIndexOf('.')
        if (index == -1) return filename
        return filename.substring(0, index).takeUnless { it.isEmpty() }
    }

    @JvmStatic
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

    @JvmStatic
    fun createTempDir(parent: File?): File? {
        if (parent == null) return null
        val now = System.currentTimeMillis()
        for (i in 0 until 100) {
            val file = File(parent, (now + i).toString())
            if (!file.exists() && file.mkdirs()) return file
        }
        return null
    }

    @JvmStatic
    fun rename(from: File, to: File): Boolean {
        if (!from.isFile || to.exists()) return false
        if (from.renameTo(to) && !from.exists() && to.isFile) return true
        try {
            FileInputStream(from).use { input ->
                FileOutputStream(to).use { output -> IOUtils.copy(input, output) }
            }
        } catch (e: IOException) {
            Log.e("FileUtils", "Error copying file during rename", e)
            to.delete()
            return false
        }
        from.delete()
        return true
    }
}
