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
package com.hippo.ehviewer.client

import android.webkit.CookieManager
import android.webkit.ValueCallback
import com.hippo.ehviewer.EhApplication
import com.hippo.network.CookieKey
import com.hippo.network.CookieSet
import com.hippo.network.CookiesDatabase
import java.io.IOException
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.Response

object EhCookieStore : CookieJar, Interceptor {
    private val requestGeneration = ThreadLocal<Long>()
    private val store by lazy { CookieSet(CookiesDatabase.open(EhApplication.application)) }
    private val webViewLock = Mutex()
    private var currentSession: WebViewSession? = null

    const val KEY_CLOUDFLARE = "cf_clearance"
    const val KEY_HATH_PERKS = "hath_perks"
    const val KEY_IPB_MEMBER_ID = "ipb_member_id"
    const val KEY_IPB_PASS_HASH = "ipb_pass_hash"
    const val KEY_IGNEOUS = "igneous"
    const val KEY_QUOTA = "iq"
    const val KEY_SETTINGS_PROFILE = "sp"
    const val KEY_STAR = "star"
    private const val KEY_UTMP = "__utmp"
    private const val KEY_CONTENT_WARNING = "nw"
    private const val CONTENT_WARNING_NOT_SHOW = "1"
    private val tipsCookie: Cookie = Cookie.Builder()
        .name(KEY_CONTENT_WARNING)
        .value(CONTENT_WARNING_NOT_SHOW)
        .domain(EhUrl.DOMAIN_E)
        .path("/")
        .expiresAt(Long.MAX_VALUE)
        .build()

    suspend fun hasSignedIn(): Boolean = signedIn(store.snapshot())

    private fun signedIn(cookies: Collection<Cookie>): Boolean {
        val url = EhUrl.HOST_E.toHttpUrl()
        return cookies.any { it.name == KEY_IPB_MEMBER_ID && it.matches(url) } &&
            cookies.any { it.name == KEY_IPB_PASS_HASH && it.matches(url) }
    }

    suspend fun accountCookies(): List<Cookie>? {
        val cookies = store.snapshot()
        return if (signedIn(cookies)) cookies.forUrl(EhUrl.HOST_EX.toHttpUrl()) else null
    }

    suspend fun copyCookie(domain: String, newDomain: String, name: String, path: String = "/") {
        store.update {
            get(CookieKey(name, domain, path))?.let { cookie ->
                val copy = cookie.copyTo(newDomain)
                put(CookieKey(copy), copy)
            }
        }
    }

    suspend fun deleteCookie(url: HttpUrl, name: String) {
        store.update { remove(CookieKey(name, url.host)) }
    }

    suspend fun replaceAll(cookies: List<Cookie>) {
        webViewLock.withLock {
            store.update(reset = true) { cookies.associateByTo(this, ::CookieKey) }
            currentSession = null
        }
    }

    suspend fun clear() = replaceAll(emptyList())

    suspend fun getCookieHeader(url: HttpUrl): String = getCookies(url).joinToString("; ") { "${it.name}=${it.value}" }

    suspend fun getCookieValue(url: HttpUrl, name: String): String? = getCookies(url).firstOrNull { it.name == name }?.value

    suspend fun getCookies(url: HttpUrl): List<Cookie> = store.snapshot().forUrl(url)

    // RFC 6265 section 5.4: more specific paths first.
    private fun Collection<Cookie>.forUrl(url: HttpUrl) = filter { it.matches(url) }.sortedByDescending { it.path.length }

    private fun Cookie.copyTo(domain: String, expiry: Long? = null, hostOnly: Boolean = this.hostOnly): Cookie = newBuilder().apply {
        if (hostOnly) hostOnlyDomain(domain) else domain(domain)
        if (expiry != null) expiresAt(expiry)
    }.build()

    // CookieManager is process-wide. A later load or sign-out invalidates older WebView callbacks.
    suspend fun loadForWebView(url: String, filter: (Cookie) -> Boolean = { true }): WebViewSession = withContext(Dispatchers.Main.immediate) {
        webViewLock.withLock {
            val cookies = getCookies(url.toHttpUrl()).filter(filter)
            val manager = CookieManager.getInstance()
            currentSession = null
            awaitCookieMutation { callback -> manager.removeAllCookies(callback) }
            for (cookie in cookies) {
                awaitCookieMutation { callback -> manager.setCookie(url, cookie.toString(), callback) }
            }
            ensureActive()
            WebViewSession(url).also { currentSession = it }
        }
    }

    private suspend fun awaitCookieMutation(start: (ValueCallback<Boolean>) -> Unit) {
        currentCoroutineContext().ensureActive()
        // CookieManager cannot cancel an in-flight write. Keep the lock until its callback arrives.
        withContext(NonCancellable) {
            suspendCancellableCoroutine { continuation -> start { continuation.resume(Unit) } }
        }
    }

    class WebViewSession internal constructor(private val url: String) {
        private fun read(source: String, target: HttpUrl): List<Cookie> = CookieManager.getInstance().getCookie(source)
            ?.split(';')?.mapNotNull { Cookie.parse(target, it.trim()) }.orEmpty()

        suspend fun saveFromWebView(source: String = url, filter: (Cookie) -> Boolean): Boolean = webViewLock.withLock {
            if (currentSession !== this) return false
            val expiry = System.currentTimeMillis() + 365L * 24 * 60 * 60 * 1000
            val cookies = read(source, source.toHttpUrl()).filter(filter).map { it.copyTo(it.domain, expiry) }
            if (cookies.isEmpty()) return false
            store.update { cookies.associateByTo(this, ::CookieKey) }
            true
        }

        suspend fun saveSettings() = webViewLock.withLock {
            if (currentSession !== this) return@withLock
            val host = url.toHttpUrl().newBuilder().encodedPath("/").build()
            val cookies = read(url, host)
            if (cookies.isEmpty()) return@withLock
            store.update {
                remove(CookieKey(KEY_SETTINGS_PROFILE, host.host))
                cookies.filter { it.name == KEY_CLOUDFLARE || it.name == KEY_SETTINGS_PROFILE }
                    .map { it.copyTo(host.host, Long.MAX_VALUE, hostOnly = false) }.associateByTo(this, ::CookieKey)
            }
        }

        suspend fun signIn(target: HttpUrl): Boolean = webViewLock.withLock {
            if (currentSession !== this) return false
            val cookies = read(EhUrl.HOST_E, target)
            if (cookies.none { it.name == KEY_IPB_MEMBER_ID } || cookies.none { it.name == KEY_IPB_PASS_HASH }) return false
            store.update(reset = true) {
                for (domain in listOf(EhUrl.DOMAIN_EX, EhUrl.DOMAIN_E)) {
                    cookies.map { it.copyTo(domain, Long.MAX_VALUE, hostOnly = false) }.associateByTo(this, ::CookieKey)
                }
            }
            currentSession = null
            true
        }
    }

    // OkHttp calls CookieJar on the interceptor thread, including redirects. Discard late responses after sign-out.
    override fun intercept(chain: Interceptor.Chain): Response {
        val previous = requestGeneration.get()
        requestGeneration.set(store.generation)
        return try {
            chain.proceed(chain.request())
        } finally {
            if (previous == null) requestGeneration.remove() else requestGeneration.set(previous)
        }
    }

    // OkHttp's synchronous CookieJar must finish a response batch before a redirect can read it.
    override fun loadForRequest(url: HttpUrl): List<Cookie> = runBlocking {
        val generation = requestGeneration.get()
        val cookies = getCookies(url)
        if (generation != null && generation != store.generation) throw IOException("Account changed during request")
        if (tipsCookie.matches(url)) cookies.filterNot { it.name == KEY_CONTENT_WARNING } + tipsCookie else cookies
    }

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        // See https://github.com/Ehviewer-Overhauled/Ehviewer/issues/873
        val accepted = cookies.filterNot { it.name == KEY_UTMP }
        if (accepted.isEmpty()) return
        val generation = requestGeneration.get()
        runBlocking { store.update(expectedGeneration = generation) { accepted.associateByTo(this, ::CookieKey) } }
    }
}
