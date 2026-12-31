/*
 * Copyright 2019 Hippo Seven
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
package com.hippo.ehviewer.client

import android.content.Context
import android.util.Log
import com.hippo.ehviewer.AppConfig
import com.hippo.ehviewer.EhApplication
import com.hippo.ehviewer.EhApplication.Companion.nonCacheOkHttpClient
import com.hippo.ehviewer.R
import com.hippo.ehviewer.Settings
import com.hippo.unifile.UniFile
import com.hippo.unifile.sha1
import com.hippo.yorozuya.FileUtils
import com.hippo.yorozuya.copyToFile
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request
import okhttp3.coroutines.executeAsync
import okio.buffer
import okio.source
import org.json.JSONException
import org.json.JSONObject

// Match Kotlin's ignoreCase comparison without folding characters on every lookup.
private fun String.toMatchKey(): String = buildString(length) {
    for (char in this@toMatchKey) {
        if (char != ' ') append(char.uppercaseChar().lowercaseChar())
    }
}.let { if (it == this) this else it }

private class TagEntry(val name: String, val translation: String) {
    val nameKey = name.toMatchKey()
    val translationKey = translation.toMatchKey()
}

private class TagGroup(json: JSONObject) {
    val byName = json.keys().asSequence().associateWith { TagEntry(it, json.getString(it)) }
    private val entries = byName.values.toTypedArray()

    // One bit per tag, grouped by the low byte of each character. Collisions only add candidates;
    // matchRank still checks the complete name and translation in their original order.
    private val blocks = (entries.size + 63) / 64
    private val index = LongArray(256 * blocks)

    init {
        entries.forEachIndexed { i, entry ->
            indexKey(i, entry.nameKey)
            indexKey(i, entry.translationKey)
        }
    }

    private fun indexKey(i: Int, key: String) {
        for (char in key) {
            val offset = (char.code and 255) * blocks + i / 64
            index[offset] = index[offset] or (1L shl (i % 64))
        }
    }

    inline fun forEachCandidate(scope: CoroutineScope, key: String, action: (TagEntry) -> Unit) {
        val keyLength = minOf(key.length, 8) // Bound filtering work for long pasted text.
        for (block in 0 until blocks) {
            scope.ensureActive()
            var bits = -1L
            for (j in 0 until keyLength) {
                bits = bits and index[(key[j].code and 255) * blocks + block]
                if (bits == 0L) break
            }
            while (bits != 0L) {
                val i = block * 64 + bits.countTrailingZeroBits()
                if (i >= entries.size) break
                action(entries[i])
                bits = bits and (bits - 1)
            }
        }
    }
}

private typealias TagGroups = Map<String, TagGroup>

object EhTagDatabase {
    private val TAG = EhTagDatabase::class.java.simpleName
    private const val NAMESPACE_PREFIX = "n"
    private const val UPDATE_INTERVAL = 3 * 24 * 3600 * 1000
    private const val TYPE_EQUAL = 0
    private const val TYPE_START = 1
    private const val TYPE_CONTAIN = 2
    private const val TYPE_NO_MATCH = 3

    @Volatile
    private var tagGroups: TagGroups? = null
    private val dir = AppConfig.filesDirectory("tag-translations")
    private val translationMetadata = getMetadata(EhApplication.application)
    private val updateLock = Mutex()

    fun isInitialized(): Boolean = tagGroups != null

    private fun JSONObject.toTagGroups(): TagGroups = keys().asSequence().associateWith { TagGroup(getJSONObject(it)) }

    fun getTranslation(prefix: String? = NAMESPACE_PREFIX, tag: String?): String? = tagGroups?.get(prefix)?.byName?.get(tag)
        ?.translation?.trim()?.takeIf { it.isNotEmpty() }

    data class Suggestion(val hint: String?, val keyword: String)

    suspend fun suggest(keyword: String, translate: Boolean): List<Suggestion> = withContext(Dispatchers.Default) {
        val snapshot = tagGroups ?: return@withContext emptyList()
        val namespace = keyword.substringBefore(':')
        val tag = keyword.substringAfter(':', "")
        val prefix = namespaceToPrefix(namespace) ?: namespace
        val group = snapshot[prefix]?.takeIf { tag.isNotEmpty() && prefix != NAMESPACE_PREFIX }
        val groups = if (group != null) mapOf(prefix to group) else snapshot
        val input = if (group != null) tag else keyword
        val inputKey = input.toMatchKey()
        val matches = List(3) { mutableListOf<Suggestion>() }
        for ((groupPrefix, tags) in groups) {
            tags.forEachCandidate(this, inputKey) { entry ->
                val name = entry.name
                val nameRank = matchRank(entry.nameKey, inputKey, exact = translate || name == input)
                val rank = if (translate && nameRank != TYPE_EQUAL) {
                    minOf(nameRank, matchRank(entry.translationKey, inputKey, exact = true))
                } else {
                    nameRank
                }
                if (rank == TYPE_NO_MATCH) return@forEachCandidate
                val formatted = if (groupPrefix == NAMESPACE_PREFIX) "$name:" else "$groupPrefix:$name"
                matches[rank].add(Suggestion(entry.translation.takeIf { translate }, formatted))
            }
        }
        matches[TYPE_EQUAL].apply {
            addAll(matches[TYPE_START])
            addAll(matches[TYPE_CONTAIN])
        }
    }

    private fun matchRank(value: String, input: String, exact: Boolean): Int = when (value.indexOf(input)) {
        -1 -> TYPE_NO_MATCH
        0 -> when {
            value.length != input.length -> TYPE_START
            exact -> TYPE_EQUAL
            else -> TYPE_NO_MATCH
        }
        else -> TYPE_CONTAIN
    }

    private val NAMESPACE_TO_PREFIX = mapOf(
        "artist" to "a",
        "character" to "c",
        "cosplayer" to "cos",
        "female" to "f",
        "group" to "g",
        "language" to "l",
        "location" to "loc",
        "male" to "m",
        "mixed" to "x",
        "other" to "o",
        "parody" to "p",
        "reclass" to "r",
    )

    fun namespaceToPrefix(namespace: String): String? = NAMESPACE_TO_PREFIX[namespace]

    fun prefixToNamespace(prefix: String): String? = NAMESPACE_TO_PREFIX.entries.firstOrNull { it.value == prefix }?.key

    private fun getMetadata(context: Context): TranslationMetadata? = context.resources.getStringArray(R.array.tag_translation_metadata)
        .takeIf { it.size == 4 }
        ?.let { TranslationMetadata(it[0], it[1], it[2], it[3]) }

    fun isTranslatable(context: Context): Boolean = context.resources.getBoolean(R.bool.tag_translatable)

    private fun getFileContent(file: File): String? = runCatching {
        file.source().buffer().use { it.readString(StandardCharsets.UTF_8) }
    }.getOrNull()

    private fun checkData(sha1: String?, data: File): Boolean = try {
        sha1 != null && data.isFile && sha1 == UniFile.fromFile(data).sha1()
    } catch (e: IOException) {
        Log.e(TAG, "Unable to verify tag translations", e)
        false
    }

    private suspend fun save(url: String, file: File): Boolean {
        val request: Request = Request.Builder().url(url).build()
        val call = nonCacheOkHttpClient.newCall(request)
        runCatching {
            call.executeAsync().use { response ->
                if (!response.isSuccessful) {
                    return false
                }
                response.body.use {
                    it.copyToFile(file)
                }
                return true
            }
        }.onFailure {
            file.delete()
            if (it is CancellationException) throw it
            Log.e(TAG, "Error", it)
        }
        return false
    }

    suspend fun read() = withContext(Dispatchers.IO) {
        val metadata = translationMetadata ?: return@withContext
        val directory = dir ?: return@withContext
        updateLock.withLock {
            if (isInitialized()) return@withLock
            val sha1File = File(directory, metadata.sha1Name)
            val dataFile = File(directory, metadata.dataName)
            val groups = if (checkData(getFileContent(sha1File), dataFile)) readGroups(dataFile) else null
            if (groups != null) {
                tagGroups = groups
            } else {
                FileUtils.delete(sha1File)
                FileUtils.delete(dataFile)
                Settings.putTranslationsLastUpdate(-1)
            }
            updateLocked(directory, metadata, force = groups == null)
        }
    }

    suspend fun update(force: Boolean = false) = withContext(Dispatchers.IO) {
        val metadata = translationMetadata ?: return@withContext
        val directory = dir ?: return@withContext
        updateLock.withLock { updateLocked(directory, metadata, force) }
    }

    private suspend fun updateLocked(directory: File, metadata: TranslationMetadata, force: Boolean) {
        val time = System.currentTimeMillis()
        if (!force && time - Settings.translationsLastUpdate <= UPDATE_INTERVAL) return

        val sha1File = File(directory, metadata.sha1Name)
        val dataFile = File(directory, metadata.dataName)
        val tempSha1 = File(directory, "${metadata.sha1Name}.tmp")
        val tempData = File(directory, "${metadata.dataName}.tmp")
        try {
            if (!save(metadata.sha1Url, tempSha1)) return
            val checksum = getFileContent(tempSha1) ?: return
            if (checksum != getFileContent(sha1File) || !isInitialized()) {
                if (!save(metadata.dataUrl, tempData) || !checkData(checksum, tempData)) return
                val groups = readGroups(tempData) ?: return
                if (!tempData.renameTo(dataFile) || !tempSha1.renameTo(sha1File)) return
                tagGroups = groups
            }
            Settings.putTranslationsLastUpdate(time)
        } catch (e: IOException) {
            Log.e(TAG, "Unable to update tag translations", e)
        } finally {
            FileUtils.delete(tempSha1)
            FileUtils.delete(tempData)
        }
    }

    private fun readGroups(file: File): TagGroups? = try {
        getFileContent(file)?.let { JSONObject(it).toTagGroups() }
    } catch (e: JSONException) {
        Log.e(TAG, "Unable to parse tag translations", e)
        null
    }

    private data class TranslationMetadata(
        val sha1Name: String,
        val sha1Url: String,
        val dataName: String,
        val dataUrl: String,
    )
}
