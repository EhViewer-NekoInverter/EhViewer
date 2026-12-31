/*
 * Copyright 2017 Hippo Seven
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
package com.hippo.network

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Cookie

internal data class CookieKey(val name: String, val domain: String, val path: String = "/") {
    constructor(cookie: Cookie) : this(cookie.name, cookie.domain, cookie.path)
}

internal class CookieSet(private val dao: CookiesDao, private val clock: () -> Long = System::currentTimeMillis) {
    private val mutex = Mutex()
    private var cache: Map<CookieKey, Cookie>? = null

    @Volatile
    var generation = 0L
        private set

    suspend fun snapshot(): Collection<Cookie> = mutex.withLock {
        val cookies = cache ?: load()
        val now = clock()
        if (cookies.values.none { it.expiresAt <= now }) return@withLock cookies.values
        val active = cookies.filterValues { it.expiresAt > now }
        commit(cookies, active, reset = false)
        active.values
    }

    suspend fun update(
        reset: Boolean = false,
        expectedGeneration: Long? = null,
        edit: MutableMap<CookieKey, Cookie>.() -> Unit,
    ) = mutex.withLock {
        if (expectedGeneration != null && expectedGeneration != generation) return@withLock
        val previous = if (reset) emptyMap() else cache ?: load()
        val now = clock()
        val next = previous.toMutableMap()
        next.values.removeAll { it.expiresAt <= now }
        next.edit()
        next.values.removeAll { it.expiresAt <= now }
        commit(previous, next, reset)
    }

    private suspend fun commit(previous: Map<CookieKey, Cookie>, next: Map<CookieKey, Cookie>, reset: Boolean) {
        val removed = previous.filter { [key, cookie] -> cookie.persistent && cookie != next[key] }.keys.toList()
        val added = next.filter { [key, cookie] -> cookie.persistent && cookie != previous[key] }.values.map { it.toCookie() }
        // Cancellation must not interrupt publication after Room has committed the transaction.
        withContext(NonCancellable) {
            if (reset || removed.isNotEmpty() || added.isNotEmpty()) dao.applyChanges(reset, removed, added)
            cache = next
            if (reset) generation++
        }
    }

    private suspend fun load(): Map<CookieKey, Cookie> {
        val rows = dao.list()
        val now = clock()
        val cookies = rows.associateBy { CookieKey(it.name, it.domain, it.path) }
            .filterValues { it.persistent && it.expiresAt > now }
            .mapValues { it.value.toOkHttp3Cookie() }
        // Legacy databases may contain duplicate identities, expired rows or session cookies.
        if (cookies.size != rows.size) {
            dao.applyChanges(true, emptyList(), cookies.values.map { it.toCookie() })
        }
        cache = cookies
        return cookies
    }
}
