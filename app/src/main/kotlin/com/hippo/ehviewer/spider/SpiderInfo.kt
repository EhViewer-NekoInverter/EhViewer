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
package com.hippo.ehviewer.spider

import android.util.Log
import coil3.disk.DiskCache
import com.hippo.ehviewer.EhApplication
import com.hippo.ehviewer.coil.edit
import com.hippo.unifile.UniFile
import com.hippo.unifile.openInputStream
import com.hippo.unifile.openOutputStream
import com.hippo.util.runSuspendCatching
import com.hippo.yorozuya.NumberUtils
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import kotlinx.serialization.Serializable
import kotlinx.serialization.cbor.Cbor
import kotlinx.serialization.decodeFromByteArray
import kotlinx.serialization.encodeToByteArray
import okio.buffer
import okio.source

@Serializable
class SpiderInfo(
    val gid: Long,
    var token: String? = null,
    val pages: Int,
    val pTokenMap: MutableMap<Int, String> = mutableMapOf(),
    var startPage: Int = 0,
    var previewPages: Int = -1,
    var previewPerPage: Int = -1,
    var upgradeFrom: Long? = null,
) {
    // The map is filled by the workers while it may be read or saved by other threads, so all access is guarded by its own monitor
    fun pTokenAt(index: Int): String? = synchronized(pTokenMap) { pTokenMap[index] }

    fun putPToken(index: Int, pToken: String) {
        synchronized(pTokenMap) { pTokenMap[index] = pToken }
    }
}

private val cbor = Cbor { ignoreUnknownKeys = true }

private val spiderInfoCache by lazy {
    DiskCache.Builder()
        .directory(EhApplication.cacheDir / "spider_info_v2")
        .maxSizeBytes(20 * 1024 * 1024)
        .build()
}

fun readFromUniFile(file: UniFile): SpiderInfo? = runCatching {
    file.openInputStream().use { cbor.decodeFromByteArray<SpiderInfo>(it.readBytes()) }
}.getOrNull() ?: runCatching {
    file.openInputStream().use { readLegacySpiderInfo(it) }
}.onFailure {
    Log.e(TAG, "Error", it)
}.getOrNull()

fun SpiderInfo.saveToUniFile(file: UniFile) = runSuspendCatching {
    val bytes = synchronized(pTokenMap) { cbor.encodeToByteArray(this@saveToUniFile) }
    file.openOutputStream().use {
        it.write(bytes)
        runCatching { it.fd.sync() }
    }
}.onFailure {
    Log.e(TAG, "Error", it)
}

fun readFromCache(gid: Long): SpiderInfo? = runCatching {
    spiderInfoCache.openSnapshot(gid.toString())?.use {
        cbor.decodeFromByteArray<SpiderInfo>(it.data.toFile().readBytes())
    }
}.onFailure {
    Log.e(TAG, "Error", it)
}.getOrNull()

fun SpiderInfo.saveToCache() = runSuspendCatching {
    val bytes = synchronized(pTokenMap) { cbor.encodeToByteArray(this@saveToCache) }
    spiderInfoCache.edit(gid.toString()) {
        data.toFile().writeBytes(bytes)
    }
}.onFailure {
    Log.e(TAG, "Error", it)
}

private fun readLegacySpiderInfo(inputStream: InputStream): SpiderInfo? {
    val source = inputStream.source().buffer()
    fun read(): String = source.readUtf8LineStrict()
    fun readInt(): Int = read().toInt()
    fun readLong(): Long = read().toLong()
    fun getVersion(str: String): Int = if (str.startsWith(VERSION_STR)) {
        NumberUtils.parseIntOr(str.substring(VERSION_STR.length), -1)
    } else {
        1
    }
    val version = getVersion(read())
    var startPage = 0
    when (version) {
        VERSION -> {
            // Read next line
            startPage = read().toInt(16).coerceAtLeast(0)
        }
        1 -> {
            // pass
        }
        else -> {
            // Invalid version
            return null
        }
    }
    val gid = readLong()
    val token = read()
    read() // Deprecated, mode, skip it
    val previewPages = readInt()
    val previewPerPage = if (version == 1) 0 else readInt()
    val pages = readInt()
    if (gid == -1L || pages <= 0) return null
    val pTokenMap = mutableMapOf<Int, String>()
    while (true) {
        val line = try {
            read()
        } catch (_: EOFException) {
            break
        } catch (e: IOException) {
            Log.w(TAG, "Unable to read remaining legacy page tokens", e)
            break
        }
        val pos = line.indexOf(' ')
        if (pos <= 0) continue
        val index = line.substring(0, pos).toIntOrNull() ?: break
        val pToken = line.substring(pos + 1)
        if (pToken.isNotEmpty()) pTokenMap[index] = pToken
    }
    return SpiderInfo(gid, token, pages, pTokenMap, startPage, previewPages, previewPerPage)
}

private val TAG = SpiderInfo::class.java.simpleName
private const val VERSION_STR = "VERSION"
private const val VERSION = 2
