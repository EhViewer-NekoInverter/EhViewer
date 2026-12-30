package com.hippo.ehviewer.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.lifecycle.lifecycleScope
import com.hippo.ehviewer.client.EhCookieStore
import com.hippo.ehviewer.util.setDefaultSettings
import com.hippo.util.launchUI

class WebViewActivity : EhActivity() {
    private var webView: WebView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent.extras?.getString(KEY_URL) ?: return
        val browser = WebView(applicationContext).apply { setDefaultSettings() }
        webView = browser
        setContentView(browser)
        lifecycleScope.launchUI {
            val session = EhCookieStore.loadForWebView(url) { it.name != EhCookieStore.KEY_CLOUDFLARE }
            browser.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    lifecycleScope.launchUI {
                        if (session.saveFromWebView(url) { it.name == EhCookieStore.KEY_CLOUDFLARE }) finish()
                    }
                }
            }
            browser.loadUrl(url)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        webView?.destroy()
        webView = null
    }

    companion object {
        const val KEY_URL = "url"

        fun newIntent(context: Context, url: String): Intent = Intent(context, WebViewActivity::class.java).apply {
            putExtra(KEY_URL, url)
        }
    }
}
