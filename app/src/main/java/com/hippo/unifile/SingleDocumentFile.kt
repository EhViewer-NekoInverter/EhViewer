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
package com.hippo.unifile

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor

internal class SingleDocumentFile(parent: UniFile?, context: Context, override val uri: Uri) : UniFile(parent) {
    private val context = context.applicationContext

    override fun createFile(displayName: String): UniFile? = null

    override fun createDirectory(displayName: String): UniFile? = null

    override val name: String?
        get() = DocumentsContractUtils.getName(context, uri)
    override val type: String?
        get() = DocumentsContractUtils.getType(context, uri)
    override val isDirectory: Boolean
        get() = DocumentsContractUtils.isDirectory(context, uri)
    override val isFile: Boolean
        get() = DocumentsContractUtils.isFile(context, uri)

    override fun lastModified(): Long = DocumentsContractUtils.lastModified(context, uri)

    override fun length(): Long = DocumentsContractUtils.length(context, uri)

    override fun canRead(): Boolean = DocumentsContractUtils.canRead(context, uri)

    override fun canWrite(): Boolean = DocumentsContractUtils.canWrite(context, uri)

    override fun ensureDir(): Boolean = isDirectory

    override fun ensureFile(): Boolean = isFile

    override fun subFile(displayName: String): UniFile? = null

    override fun delete(): Boolean = DocumentsContractUtils.delete(context, uri)

    override fun exists(): Boolean = DocumentsContractUtils.exists(context, uri)

    override fun listFiles(): Array<UniFile>? = null

    override fun listFiles(filter: FilenameFilter?): Array<UniFile>? = null

    override fun findFile(displayName: String): UniFile? = null

    override fun renameTo(displayName: String): Boolean = false

    override fun openFileDescriptor(mode: String): ParcelFileDescriptor = Contracts.openFileDescriptor(context, uri, mode)
}
