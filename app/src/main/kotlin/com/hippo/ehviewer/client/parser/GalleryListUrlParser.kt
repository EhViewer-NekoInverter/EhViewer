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
package com.hippo.ehviewer.client.parser

import android.util.Log
import androidx.core.net.toUri
import com.hippo.ehviewer.client.EhUrl
import com.hippo.ehviewer.client.data.ListUrlBuilder
import com.hippo.util.isAtLeastT
import java.io.UnsupportedEncodingException
import java.net.MalformedURLException
import java.net.URL
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

object GalleryListUrlParser {
    private val TAG = GalleryListUrlParser::class.java.simpleName
    private val VALID_HOSTS = setOf(EhUrl.DOMAIN_EX, EhUrl.DOMAIN_E, EhUrl.DOMAIN_LOFI)
    private const val PATH_NORMAL = "/"
    private const val PATH_UPLOADER = "/uploader/"
    private const val PATH_TAG = "/tag/"
    private const val PATH_TOPLIST = "/toplist.php"
    fun parse(urlStr: String): ListUrlBuilder? {
        val url = try {
            URL(urlStr)
        } catch (_: MalformedURLException) {
            return null
        }
        if (url.host !in VALID_HOSTS) {
            return null
        }
        val path = url.path ?: return null
        return if (path == PATH_NORMAL || path.isEmpty()) {
            val builder = ListUrlBuilder()
            builder.setQuery(url.query)
            builder
        } else if (path.startsWith(PATH_UPLOADER)) {
            parseUploader(path)
        } else if (path.startsWith(PATH_TAG)) {
            parseTag(path)
        } else if (path.startsWith(PATH_TOPLIST)) {
            parseToplist(urlStr)
        } else if (path.startsWith("/")) {
            val category = try {
                path.substring(1).toInt()
            } catch (_: NumberFormatException) {
                return null
            }
            val builder = ListUrlBuilder()
            builder.setQuery(url.query)
            builder.category = category
            builder
        } else {
            null
        }
    }

    // TODO get page
    private fun parseUploader(path: String): ListUrlBuilder? {
        val prefixLength = PATH_UPLOADER.length
        val index = path.indexOf('/', prefixLength)
        val uploader = decodePathValue(
            if (index < 0) {
                path.substring(prefixLength)
            } else {
                path.substring(prefixLength, index)
            },
        ) ?: return null
        if (uploader.isEmpty()) {
            return null
        }
        val builder = ListUrlBuilder()
        builder.mode = ListUrlBuilder.MODE_UPLOADER
        builder.keyword = uploader
        return builder
    }

    // TODO get page
    private fun parseTag(path: String): ListUrlBuilder? {
        val prefixLength = PATH_TAG.length
        val index = path.indexOf('/', prefixLength)
        val tag = decodePathValue(
            if (index < 0) {
                path.substring(prefixLength)
            } else {
                path.substring(prefixLength, index)
            },
        ) ?: return null
        if (tag.isEmpty()) {
            return null
        }
        val builder = ListUrlBuilder()
        builder.mode = ListUrlBuilder.MODE_TAG
        builder.keyword = tag
        return builder
    }

    private fun decodePathValue(value: String): String? = if (isAtLeastT) {
        URLDecoder.decode(value, StandardCharsets.UTF_8)
    } else {
        try {
            URLDecoder.decode(value, StandardCharsets.UTF_8.displayName())
        } catch (e: UnsupportedEncodingException) {
            Log.e(TAG, "Error", e)
            null
        }
    }

    // TODO get page
    private fun parseToplist(path: String): ListUrlBuilder? {
        val uri = path.toUri()
        val tl = uri.getQueryParameter("tl")?.toIntOrNull() ?: return null
        if (tl !in 11..15) {
            return null
        }
        val builder = ListUrlBuilder()
        builder.mode = ListUrlBuilder.MODE_TOPLIST
        builder.keyword = tl.toString()
        return builder
    }
}
