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

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Log
import android.webkit.MimeTypeMap

internal class TreeDocumentFile(
    parent: UniFile?,
    context: Context,
    override var uri: Uri,
    private val filename: String? = null,
) : UniFile(parent) {
    private val context = context.applicationContext

    override fun createFile(displayName: String): UniFile? {
        val child = findFile(displayName)
        return if (child != null) {
            if (child.isFile) {
                child
            } else {
                Log.w(
                    TAG,
                    "Try to create file $displayName, but it is not file",
                )
                null
            }
        } else {
            val index = displayName.lastIndexOf('.')
            if (index > 0) {
                val name = displayName.substring(0, index)
                val extension = displayName.substring(index + 1)
                val mimeType = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
                if (!mimeType.isNullOrEmpty()) {
                    val result = DocumentsContractUtils.createFile(context, uri, mimeType, name)
                    return if (result != null) {
                        TreeDocumentFile(
                            this,
                            context,
                            result,
                            displayName,
                        )
                    } else {
                        null
                    }
                }
            }

            // Not dot in displayName or dot is the first char or can't get MimeType
            val result = DocumentsContractUtils.createFile(
                context,
                uri,
                "application/octet-stream",
                displayName,
            )
            if (result != null) {
                TreeDocumentFile(
                    this,
                    context,
                    result,
                    displayName,
                )
            } else {
                null
            }
        }
    }

    override fun createDirectory(displayName: String): UniFile? {
        val child = findFile(displayName)
        return if (child != null) {
            if (child.isDirectory) {
                child
            } else {
                null
            }
        } else {
            val result = DocumentsContractUtils.createDirectory(context, uri, displayName)
            if (result != null) {
                TreeDocumentFile(
                    this,
                    context,
                    result,
                    displayName,
                )
            } else {
                null
            }
        }
    }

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

    override fun ensureDir(): Boolean {
        if (isDirectory) {
            return true
        } else if (isFile) {
            return false
        }
        val filename = filename ?: return false
        return parentFile?.takeIf { it.ensureDir() }?.createDirectory(filename) != null
    }

    override fun ensureFile(): Boolean {
        if (isFile) {
            return true
        } else if (isDirectory) {
            return false
        }
        val filename = filename ?: return false
        return parentFile?.takeIf { it.ensureDir() }?.createFile(filename) != null
    }

    override fun subFile(displayName: String): UniFile {
        val childUri = DocumentsContractUtils.buildChildUri(uri, displayName)
        return TreeDocumentFile(this, context, childUri, displayName)
    }

    override fun delete(): Boolean = DocumentsContractUtils.delete(context, uri)

    override fun exists(): Boolean = DocumentsContractUtils.exists(context, uri)

    private fun getFilenameForUri(uri: Uri): String? = uri.path
        ?.takeIf { '/' in it }
        ?.substringAfterLast('/')

    override fun listFiles(): Array<UniFile> {
        val result = DocumentsContractUtils.listFiles(context, uri)
        return result.map { TreeDocumentFile(this, context, it, getFilenameForUri(it)) }.toTypedArray()
    }

    override fun listFiles(filter: FilenameFilter?): Array<UniFile> {
        if (filter == null) {
            return listFiles()
        }
        return DocumentsContractUtils.listFiles(context, uri).mapNotNull { childUri ->
            val name = getFilenameForUri(childUri)
            if (filter.accept(this, name)) {
                TreeDocumentFile(this, context, childUri, name)
            } else {
                null
            }
        }.toTypedArray()
    }

    override fun findFile(displayName: String): UniFile? {
        val childUri = DocumentsContractUtils.buildChildUri(uri, displayName)
        return if (DocumentsContractUtils.exists(context, childUri)) {
            TreeDocumentFile(
                this,
                context,
                childUri,
                displayName,
            )
        } else {
            null
        }
    }

    override fun renameTo(displayName: String): Boolean {
        val result = DocumentsContractUtils.renameTo(context, uri, displayName)
        return if (result != null) {
            uri = result
            true
        } else {
            false
        }
    }

    override fun openFileDescriptor(mode: String): ParcelFileDescriptor = Contracts.openFileDescriptor(context, uri, mode)

    companion object {
        private val TAG = TreeDocumentFile::class.java.simpleName
    }
}
