/*
 * Copyright (C) 2015 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.hippo.unifile

import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Log
import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

internal class RawFile(parent: UniFile?, private var file: File) : UniFile(parent) {
    override fun createFile(displayName: String): UniFile? {
        val target = File(file, displayName)
        return if (target.exists()) {
            if (target.isFile) {
                RawFile(this, target)
            } else {
                null
            }
        } else {
            try {
                FileOutputStream(target).use {}
                RawFile(this, target)
            } catch (e: IOException) {
                Log.w(TAG, "Failed to createFile $displayName: $e")
                null
            } catch (e: SecurityException) {
                Log.w(TAG, "Failed to createFile $displayName: $e")
                null
            }
        }
    }

    override fun createDirectory(displayName: String): UniFile? {
        val target = File(file, displayName)
        return if (target.isDirectory || target.mkdirs()) {
            RawFile(this, target)
        } else {
            null
        }
    }

    override val uri: Uri
        get() = Uri.fromFile(file)
    override val name: String
        get() = file.name
    override val type: String?
        get() = if (file.isDirectory) {
            null
        } else {
            getTypeForName(file.name)
        }
    override val isDirectory: Boolean
        get() = file.isDirectory
    override val isFile: Boolean
        get() = file.isFile

    override fun lastModified(): Long = file.lastModified()

    override fun length(): Long = file.length()

    override fun canRead(): Boolean = file.canRead()

    override fun canWrite(): Boolean = file.canWrite()

    override fun ensureDir(): Boolean = file.isDirectory || file.mkdirs()

    override fun ensureFile(): Boolean = when {
        file.exists() -> file.isFile
        else -> try {
            FileOutputStream(file).use {}
            true
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    override fun subFile(displayName: String): UniFile = RawFile(this, File(file, displayName))

    override fun delete(): Boolean {
        deleteContents(file)
        return file.delete()
    }

    override fun exists(): Boolean = file.exists()

    override fun listFiles(): Array<UniFile>? {
        val files = file.listFiles() ?: return null
        return files.map { RawFile(this, it) }.toTypedArray()
    }

    override fun listFiles(filter: FilenameFilter?): Array<UniFile>? {
        if (filter == null) {
            return listFiles()
        }
        return file.listFiles()?.mapNotNull { child ->
            if (filter.accept(this, child.name)) {
                RawFile(this, child)
            } else {
                null
            }
        }?.toTypedArray()
    }

    override fun findFile(displayName: String): UniFile? {
        val child = File(file, displayName)
        return if (child.exists()) RawFile(this, child) else null
    }

    override fun renameTo(displayName: String): Boolean {
        val target = File(file.parentFile, displayName)
        return if (file.renameTo(target)) {
            file = target
            true
        } else {
            false
        }
    }

    override fun openFileDescriptor(mode: String): ParcelFileDescriptor {
        val md = ParcelFileDescriptor.parseMode(mode)
        return ParcelFileDescriptor.open(file, md)
            ?: throw IOException("Can't open ParcelFileDescriptor")
    }

    companion object {
        private val TAG = RawFile::class.java.simpleName
        private fun getTypeForName(name: String): String {
            val lastDot = name.lastIndexOf('.')
            if (lastDot >= 0) {
                val extension = name.substring(lastDot + 1).lowercase()
                val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
                if (mime != null) {
                    return mime
                }
            }
            return "application/octet-stream"
        }

        private fun deleteContents(dir: File): Boolean {
            val files = dir.listFiles()
            var success = true
            if (files != null) {
                for (file in files) {
                    if (file.isDirectory && !deleteContents(file)) {
                        success = false
                    }
                    if (!file.delete()) {
                        Log.w(TAG, "Failed to delete $file")
                        success = false
                    }
                }
            }
            return success
        }
    }
}
