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

package com.hippo.ehviewer

import android.annotation.SuppressLint
import android.content.Context
import android.os.Environment
import android.util.Log
import com.hippo.ehviewer.client.exception.ParseException
import com.hippo.util.ReadableTime
import com.hippo.yorozuya.FileUtils
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

object AppConfig {
    const val APP_DIRNAME = "EhViewer"

    @SuppressLint("StaticFieldLeak")
    private lateinit var context: Context

    fun initialize(context: Context) {
        this.context = context.applicationContext
    }

    val externalAppDir: File?
        get() {
            if (Environment.getExternalStorageState() != Environment.MEDIA_MOUNTED) return null
            return context.getExternalFilesDir(null)?.takeIf(FileUtils::ensureDirectory)
        }

    fun directoryInExternalApp(filename: String): File? {
        val parent = externalAppDir ?: return null
        return File(parent, filename).takeIf(FileUtils::ensureDirectory)
    }

    fun fileInExternalApp(filename: String): File? {
        val parent = externalAppDir ?: return null
        return File(parent, filename).takeIf(FileUtils::ensureFile)
    }

    val defaultDownloadDir: File?
        get() = directoryInExternalApp("download")

    val externalTempDir: File?
        get() = context.externalCacheDir?.let { File(it, "temp") }
            ?.takeIf(FileUtils::ensureDirectory)

    val externalCopyTempDir: File?
        get() = context.externalCacheDir?.let { File(it, "copy") }
            ?.takeIf(FileUtils::ensureDirectory)

    val externalParseErrorDir: File?
        get() = directoryInExternalApp("parse_error")

    val externalCrashDir: File?
        get() = directoryInExternalApp("crash")

    val tempDir: File?
        get() = context.cacheDir?.let { File(it, "temp") }
            ?.takeIf(FileUtils::ensureDirectory)

    fun createTempFile(): File? = FileUtils.createTempFile(tempDir, null)

    fun saveParseErrorBody(error: ParseException, body: String?) {
        val dir = externalParseErrorDir ?: return
        val file = File(dir, "${ReadableTime.getFilenamableTime()}.txt")
        try {
            FileOutputStream(file).use { output ->
                error.message?.let {
                    output.write(it.toByteArray(Charsets.UTF_8))
                    output.write('\n'.code)
                }
                if (body != null) output.write(body.toByteArray(Charsets.UTF_8))
                output.flush()
            }
        } catch (e: IOException) {
            Log.e("AppConfig", "Unable to save parse error", e)
        }
    }

    fun filesDirectory(name: String): File? {
        val parent = context.filesDir ?: return null
        val dir = File(parent, name)
        return dir.takeIf { it.isDirectory || it.mkdirs() }
    }
}
