package eu.kanade.tachiyomi.network.interceptor

import android.content.Context
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import com.hippo.ehviewer.R
import com.hippo.ehviewer.client.EhCookieStore
import com.hippo.ehviewer.client.exception.CloudflareBypassException
import com.hippo.ehviewer.util.isWebViewOutdated
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import org.jsoup.Jsoup

class CloudflareInterceptor(val context: Context) : WebViewInterceptor(context) {
    override fun shouldIntercept(response: Response): Boolean {
        // Check if Cloudflare anti-bot is on
        return if (response.code in ERROR_CODES && response.header("Server") in SERVER_CHECK) {
            val document = Jsoup.parse(
                response.peekBody(Long.MAX_VALUE).string(),
                response.request.url.toString(),
            )

            // solve with webview only on captcha, not on geo-block
            document.getElementById("challenge-error-title") != null ||
                document.getElementById("challenge-error-text") != null
        } else {
            false
        }
    }

    override fun intercept(
        chain: Interceptor.Chain,
        request: Request,
        response: Response,
    ): Response {
        // Because OkHttp's enqueue only handles IOExceptions, wrap the exception so that
        // we don't crash the entire app
        return runCatching {
            response.close()
            runBlocking(Dispatchers.Main.immediate) {
                EhCookieStore.deleteCookie(request.url, EhCookieStore.KEY_CLOUDFLARE)
                resolveWithWebView(request)
            }
            chain.proceed(request)
        }.getOrElse { throw IOException(it) }
    }

    private suspend fun resolveWithWebView(originalRequest: Request) {
        val origRequestUrl = originalRequest.url.toString()
        val headers = parseHeaders(originalRequest.headers)
        val session = EhCookieStore.loadForWebView(origRequestUrl) { it.name != EhCookieStore.KEY_CLOUDFLARE }
        val webView = createWebView()
        val success = try {
            withTimeoutOrNull(30_000L) {
                val result = CompletableDeferred<Boolean>()
                var challengeFound = false
                webView.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, url: String) {
                        if (result.isCompleted) return
                        launch {
                            if (session.saveFromWebView { it.name == EhCookieStore.KEY_CLOUDFLARE }) {
                                result.complete(true)
                            } else if (url == origRequestUrl && !challengeFound) {
                                result.complete(false)
                            }
                        }
                    }

                    override fun onReceivedHttpError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        errorResponse: WebResourceResponse?,
                    ) {
                        if (request?.isForMainFrame == true) {
                            if (errorResponse?.statusCode in ERROR_CODES) {
                                // Found the Cloudflare challenge page.
                                challengeFound = true
                            } else {
                                // Unlock thread, the challenge wasn't found.
                                result.complete(false)
                            }
                        }
                    }
                }

                webView.loadUrl(origRequestUrl, headers)
                result.await()
            }
        } finally {
            webView.stopLoading()
            webView.destroy()
        }

        if (success != true) {
            // Prompt user to update WebView if it seems too outdated
            if (isWebViewOutdated) {
                Toast.makeText(context, R.string.information_webview_outdated, Toast.LENGTH_LONG).show()
            }

            throw CloudflareBypassException()
        }
    }
}

private val ERROR_CODES = listOf(403, 503)
private val SERVER_CHECK = setOf("cloudflare-nginx", "cloudflare")
