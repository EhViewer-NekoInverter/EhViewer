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
package com.hippo.unifile

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.IOException

internal class MediaFile(context: Context, override val uri: Uri) : UniFile(null) {
    private val context = context.applicationContext

    override fun createFile(displayName: String): UniFile? = null

    override fun createDirectory(displayName: String): UniFile? = null

    override val name: String?
        get() = MediaContract.getName(context, uri)
    override val type: String?
        get() = MediaContract.getType(context, uri)
    override val isDirectory: Boolean
        get() = false
    override val isFile: Boolean
        get() = DocumentsContractUtils.isFile(context, uri)

    override fun lastModified(): Long = MediaContract.lastModified(context, uri)

    override fun length(): Long = MediaContract.length(context, uri)

    override fun canRead(): Boolean = isFile

    override fun canWrite(): Boolean = try {
        openFileDescriptor("w").use {}
        true
    } catch (_: IOException) {
        false
    }

    override fun ensureDir(): Boolean = false

    override fun ensureFile(): Boolean = isFile

    override fun subFile(displayName: String): UniFile? = null

    override fun delete(): Boolean = false

    override fun exists(): Boolean = isFile

    override fun listFiles(): Array<UniFile>? = null

    override fun listFiles(filter: FilenameFilter?): Array<UniFile>? = null

    override fun findFile(displayName: String): UniFile? = null

    override fun renameTo(displayName: String): Boolean = false

    override fun openFileDescriptor(mode: String): ParcelFileDescriptor = Contracts.openFileDescriptor(context, uri, mode)

    companion object {
        fun isMediaUri(context: Context, uri: Uri): Boolean = MediaContract.getName(context, uri) != null
    }
}
