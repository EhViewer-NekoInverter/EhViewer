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
import com.hippo.ehviewer.util.isWebViewOutdated
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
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

    private suspend fun resolveWithWebView(originalRequest: Request, call: Call) {
        val webView = createWebView()
        val success = try {
            withTimeoutOrNull(30_000L) { verifyInWebView(originalRequest, webView, manual = false) }
        } finally {
            webView.stopLoading()
            webView.destroy()
        }

        if (success == true) return
        if (!call.isCanceled() && manualCheck.compareAndSet(expect = false, update = true)) {
            try {
                if (showManualVerification(originalRequest, call) { verifyInWebView(originalRequest, it, manual = true) }) return
            } finally {
                manualCheck.value = false
            }
        }

        if (!call.isCanceled() && isWebViewOutdated) {
            Toast.makeText(context, R.string.information_webview_outdated, Toast.LENGTH_LONG).show()
        }
        throw CloudflareBypassException()
    }

    private suspend fun verifyInWebView(request: Request, webView: WebView, manual: Boolean): Boolean = coroutineScope {
        val origin = request.url
        val originalUrl = origin.toString()
        val session = EhCookieStore.loadForWebView(originalUrl) { it.name != EhCookieStore.KEY_CLOUDFLARE }
        val result = CompletableDeferred<Boolean>()
        var challengeFound = false
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (!manual || !request.isForMainFrame) return false
                val target = request.url.toString().toHttpUrlOrNull() ?: return true
                return !target.isHttps || target.host != origin.host || target.port != origin.port
            }

            override fun onPageFinished(view: WebView, url: String) {
                if (result.isCompleted || (manual && url != view.url)) return
                launch {
                    if (session.saveFromWebView { it.name == EhCookieStore.KEY_CLOUDFLARE }) {
                        result.complete(true)
                    } else if (manual) {
                        if (!result.isCompleted && url == view.url) {
                            view.evaluateJavascript(APPLY_VERIFICATION_PAGE_STYLES, null)
                        }
                    } else if (url == originalUrl && !challengeFound) {
                        result.complete(false)
                    }
                }
            }

            @Suppress("AssignedValueIsNeverRead")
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
        }
        val headers = if (manual) emptyMap() else parseHeaders(request.headers.newBuilder().removeAll("Cookie").build())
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
