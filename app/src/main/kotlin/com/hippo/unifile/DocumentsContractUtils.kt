/*
 * Copyright (C) 2014 The Android Open Source Project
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
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.DocumentsContract

internal object DocumentsContractUtils {
    private const val PATH_DOCUMENT = "document"
    private const val PATH_TREE = "tree"

    fun isDocumentUri(context: Context, uri: Uri): Boolean = DocumentsContract.isDocumentUri(context, uri)

    fun getName(context: Context, uri: Uri): String? = Contracts.queryForString(
        context,
        uri,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        null,
    )

    private fun getRawType(context: Context, uri: Uri): String? = Contracts.queryForString(
        context,
        uri,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
        null,
    )

    fun getType(context: Context, uri: Uri): String? = getRawType(context, uri).takeUnless {
        it == DocumentsContract.Document.MIME_TYPE_DIR
    }

    fun isDirectory(context: Context, uri: Uri): Boolean = getRawType(context, uri) == DocumentsContract.Document.MIME_TYPE_DIR

    fun isFile(context: Context, uri: Uri): Boolean {
        val type = getRawType(context, uri)
        return !type.isNullOrEmpty() && type != DocumentsContract.Document.MIME_TYPE_DIR
    }

    fun lastModified(context: Context, uri: Uri): Long = Contracts.queryForLong(
        context,
        uri,
        DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        -1L,
    )

    fun length(context: Context, uri: Uri): Long = Contracts.queryForLong(context, uri, DocumentsContract.Document.COLUMN_SIZE, -1L)

    fun canRead(context: Context, uri: Uri): Boolean = context.checkCallingOrSelfUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) ==
        PackageManager.PERMISSION_GRANTED &&
        !getRawType(context, uri).isNullOrEmpty()

    fun canWrite(context: Context, uri: Uri): Boolean {
        if (
            context.checkCallingOrSelfUriPermission(uri, Intent.FLAG_GRANT_WRITE_URI_PERMISSION) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }

        val type = getRawType(context, uri)
        if (type.isNullOrEmpty()) {
            return false
        }

        val flags = Contracts.queryForInt(
            context,
            uri,
            DocumentsContract.Document.COLUMN_FLAGS,
            0,
        )
        return flags and DocumentsContract.Document.FLAG_SUPPORTS_DELETE != 0 ||
            (
                type == DocumentsContract.Document.MIME_TYPE_DIR &&
                    flags and DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE != 0
                ) ||
            flags and DocumentsContract.Document.FLAG_SUPPORTS_WRITE != 0
    }

    fun delete(context: Context, uri: Uri): Boolean = try {
        DocumentsContract.deleteDocument(context.contentResolver, uri)
    } catch (e: Throwable) {
        Utils.throwIfFatal(e)
        false
    }

    fun exists(context: Context, uri: Uri): Boolean = runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID),
            null,
            null,
            null,
        ).use { (it?.count ?: 0) > 0 }
    }.getOrElse {
        Utils.throwIfFatal(it)
        false
    }

    fun createFile(context: Context, uri: Uri, mimeType: String, displayName: String): Uri? = try {
        DocumentsContract.createDocument(
            context.contentResolver,
            uri,
            mimeType,
            displayName,
        )
    } catch (e: Throwable) {
        Utils.throwIfFatal(e)
        null
    }

    fun createDirectory(context: Context, uri: Uri, displayName: String): Uri? = createFile(context, uri, DocumentsContract.Document.MIME_TYPE_DIR, displayName)

    fun prepareTreeUri(treeUri: Uri): Uri = DocumentsContract.buildDocumentUriUsingTree(
        treeUri,
        DocumentsContract.getTreeDocumentId(treeUri),
    )

    private fun getTreeDocumentPath(documentUri: Uri): String {
        val paths = documentUri.pathSegments
        if (paths.size >= 4 && paths[0] == PATH_TREE && paths[2] == PATH_DOCUMENT) {
            return paths[3]
        }
        throw IllegalArgumentException("Invalid URI: $documentUri")
    }

    fun buildChildUri(uri: Uri, displayName: String): Uri = DocumentsContract.buildDocumentUriUsingTree(
        uri,
        "${getTreeDocumentPath(uri)}/$displayName",
    )

    fun listFiles(context: Context, uri: Uri): Array<Uri> = buildList {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
            uri,
            DocumentsContract.getDocumentId(uri),
        )
        runCatching {
            context.contentResolver.query(
                childrenUri,
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID),
                null,
                null,
                null,
            ).use { cursor ->
                cursor?.let {
                    while (it.moveToNext()) {
                        add(DocumentsContract.buildDocumentUriUsingTree(uri, it.getString(0)))
                    }
                }
            }
        }.onFailure {
            Utils.throwIfFatal(it)
        }
    }.toTypedArray()

    fun renameTo(context: Context, uri: Uri, displayName: String): Uri? = try {
        DocumentsContract.renameDocument(context.contentResolver, uri, displayName)
    } catch (e: Throwable) {
        Utils.throwIfFatal(e)
        null
    }
}
