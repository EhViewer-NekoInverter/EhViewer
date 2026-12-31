/*
 * Copyright 2026 Moedog
 *
 * This file is part of EhViewer
 *
 * EhViewer is free software: you can redistribute it and/or
 * modify it under the terms of the GNU General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * EhViewer is distributed in the hope that it will be useful, but
 * WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY
 * or FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with EhViewer.
 * If not, see <https://www.gnu.org/licenses/>.
 */
package com.hippo.network.interceptor

import android.content.Context
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import com.hippo.ehviewer.R
import com.hippo.ehviewer.Settings
import com.hippo.ehviewer.client.EhCookieStore
import com.hippo.ehviewer.client.exception.CloudflareBypassException
import com.hippo.ehviewer.ui.dialog.showManualVerification
import com.hippo.util.isWebViewOutdated
import java.io.IOException
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import org.jsoup.Jsoup

class CloudflareInterceptor(val context: Context) : WebViewInterceptor(context) {
    companion object {
        private val manualCheck = MutableStateFlow(false)
    }

    override fun shouldIntercept(response: Response): Boolean {
        if (response.header("cf-mitigated").equals("challenge", ignoreCase = true)) return true
        if (response.code !in ERROR_CODES || response.header("Server")?.lowercase() !in SERVER_CHECK) return false

        val document = Jsoup.parse(response.peekBody(128 * 1024L).string(), response.request.url.toString())
        return document.getElementById("challenge-error-title") != null ||
            document.getElementById("challenge-error-text") != null
    }

    override fun intercept(
        chain: Interceptor.Chain,
        request: Request,
        response: Response,
    ): Response {
        // Because OkHttp's enqueue only handles IOExceptions, wrap the exception so that
        // we don't crash the entire app
        return runCatching {
            val challengedRequest = response.request
            response.close()
            if (!Settings.autoCloudflareVerification) throw CloudflareBypassException()
            warmUpWebView()
            runBlocking(Dispatchers.Main.immediate) {
                EhCookieStore.deleteCookie(challengedRequest.url, EhCookieStore.KEY_CLOUDFLARE)
                resolveWithWebView(challengedRequest, chain.call())
            }
            chain.proceed(request)
        }.getOrElse { throw it as? IOException ?: IOException(it) }
    }

    private suspend fun resolveWithWebView(request: Request, call: Call) {
        val browser = VerificationBrowser()
        val webView = browser.view
        val success = try {
            coroutineScope {
                var manual = false
                val verification = async { verifyInWebView(request, browser) { manual } }
                try {
                    // Time out the wait, not the verification running in the parent scope.
                    val silentResult = withTimeoutOrNull(20_000L.milliseconds) { verification.await() }
                        ?: if (verification.isCompleted) verification.await() else null
                    when (silentResult) {
                        true -> true
                        false -> null
                        null -> withManualVerification(call) {
                            if (browser.rendererGone) return@withManualVerification false
                            val currentUrl = webView.url
                            if (currentUrl != null && !isVerificationOrigin(request.url, currentUrl)) return@withManualVerification false
                            manual = true
                            showManualVerification(request, call, webView) {
                                if (!browser.rendererGone && webView.url?.let { isVerificationOrigin(request.url, it) } == true) {
                                    webView.evaluateJavascript(APPLY_VERIFICATION_PAGE_STYLES, null)
                                }
                                verification.await()
                            }
                        }
                    }
                } finally {
                    verification.cancelAndJoin()
                }
            }
        } finally {
            browser.close()
        }
        if (success == true) return

        if (success == null && retryManualVerification(request, call)) return

        if (!call.isCanceled() && isWebViewOutdated) {
            Toast.makeText(context, R.string.information_webview_outdated, Toast.LENGTH_LONG).show()
        }
        throw CloudflareBypassException()
    }

    private suspend fun retryManualVerification(request: Request, call: Call): Boolean = withManualVerification(call) {
        val browser = VerificationBrowser()
        try {
            showManualVerification(request, call, browser.view) { verifyInWebView(request, browser) { true } }
        } finally {
            browser.close()
        }
    }

    private suspend fun withManualVerification(call: Call, verify: suspend () -> Boolean): Boolean {
        if (call.isCanceled() || !Settings.autoCloudflareVerification) return false
        if (!manualCheck.compareAndSet(expect = false, update = true)) return false
        return try {
            verify()
        } finally {
            manualCheck.value = false
        }
    }

    private fun isVerificationOrigin(origin: HttpUrl, url: String): Boolean {
        val target = url.toHttpUrlOrNull() ?: return false
        return target.isHttps && target.host == origin.host && target.port == origin.port
    }

    private inner class VerificationBrowser {
        val view = createWebView(MutableContextWrapper(context))
        var rendererGone = false
            private set

        fun onRendererGone() {
            if (rendererGone) return
            rendererGone = true
            (view.parent as? ViewGroup)?.removeView(view)
            view.destroy()
        }

        fun close() {
            if (rendererGone) return
            view.stopLoading()
            view.destroy()
        }
    }

    private suspend fun verifyInWebView(
        request: Request,
        browser: VerificationBrowser,
        isManual: () -> Boolean,
    ): Boolean = coroutineScope {
        val webView = browser.view
        val origin = request.url
        val originalUrl = origin.toString()
        var session: EhCookieStore.WebViewSession? = null
        val result = CompletableDeferred<Boolean>()
        var challengeFound = false
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = isManual() && request.isForMainFrame && !isVerificationOrigin(origin, request.url.toString())

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                if (isManual() && !isVerificationOrigin(origin, url)) {
                    view.stopLoading()
                    result.complete(false)
                }
            }

            override fun onPageFinished(view: WebView, url: String) {
                if (result.isCompleted || (isManual() && url != view.url)) return
                launch {
                    val current = session ?: return@launch
                    if (current.saveFromWebView { it.name == EhCookieStore.KEY_CLOUDFLARE }) {
                        result.complete(true)
                    } else if (isManual()) {
                        if (!result.isCompleted && url == view.url && isVerificationOrigin(origin, url)) {
                            view.evaluateJavascript(APPLY_VERIFICATION_PAGE_STYLES, null)
                        }
                    } else if (url == originalUrl && !challengeFound) {
                        result.complete(false)
                    }
                }
            }

            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                if (!request.isForMainFrame) return
                if (response.statusCode in ERROR_CODES) {
                    challengeFound = true
                } else {
                    result.complete(false)
                }
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) result.complete(false)
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                browser.onRendererGone()
                result.complete(false)
                return true
            }
        }
        session = EhCookieStore.loadForWebView(originalUrl) { it.name != EhCookieStore.KEY_CLOUDFLARE }
        if (browser.rendererGone) return@coroutineScope false
        val headers = if (isManual()) emptyMap() else parseHeaders(request.headers.newBuilder().removeAll("Cookie").build())
        webView.loadUrl(originalUrl, headers)
        result.await()
    }
}

private val ERROR_CODES = listOf(403, 503)
private val SERVER_CHECK = setOf("cloudflare-nginx", "cloudflare")

private const val APPLY_VERIFICATION_PAGE_STYLES = """
    document.querySelectorAll('h1').forEach(function (title) {
        title.style.setProperty('display', 'none', 'important');
    });
    document.querySelectorAll('.main-content').forEach(function (content) {
        content.style.setProperty('margin', '0 auto', 'important');
    });
"""
