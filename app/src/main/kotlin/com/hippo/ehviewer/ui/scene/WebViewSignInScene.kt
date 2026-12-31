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
package com.hippo.ehviewer.ui.scene

import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import androidx.lifecycle.lifecycleScope
import com.hippo.ehviewer.R
import com.hippo.ehviewer.client.EhCookieStore
import com.hippo.ehviewer.client.EhUrl
import com.hippo.ehviewer.client.EhUtils
import com.hippo.ehviewer.widget.DialogWebChromeClient
import com.hippo.util.launchUI
import com.hippo.util.setDefaultSettings
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import rikka.core.res.resolveColor

class WebViewSignInScene : SolidScene() {
    private var webView: WebView? = null

    override fun needShowLeftDrawer(): Boolean = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = FrameLayout(requireContext())

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        loadSignIn(view as FrameLayout)
    }

    private fun loadSignIn(container: FrameLayout) {
        val client = LoginWebViewClient()
        val browser = WebView(container.context).apply {
            setBackgroundColor(theme.resolveColor(android.R.attr.colorBackground))
            setDefaultSettings()
            webChromeClient = DialogWebChromeClient(context)
            webViewClient = client
        }
        webView = browser
        container.addView(browser, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        viewLifecycleOwner.lifecycleScope.launchUI {
            val session = EhCookieStore.loadForWebView(EhUrl.URL_SIGN_IN) { false }
            if (webView !== browser) return@launchUI
            client.session = session
            browser.loadUrl(EhUrl.URL_SIGN_IN)
        }
    }

    private fun destroyBrowser(browser: WebView) {
        if (webView === browser) webView = null
        (browser.parent as? ViewGroup)?.removeView(browser)
        browser.destroy()
    }

    override fun onDestroyView() {
        webView?.let(::destroyBrowser)
        super.onDestroyView()
    }

    private inner class LoginWebViewClient : WebViewClient() {
        var session: EhCookieStore.WebViewSession? = null

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            val container = view.parent as? FrameLayout
            val wasCurrent = webView === view
            destroyBrowser(view)
            if (wasCurrent && container != null) {
                val retry = Button(container.context).apply {
                    setText(R.string.refresh)
                    setOnClickListener { button ->
                        container.removeView(button)
                        loadSignIn(container)
                    }
                }
                container.addView(retry, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
            }
            return true
        }
        override fun onPageFinished(view: WebView, url: String) {
            val httpUrl = url.toHttpUrlOrNull() ?: return
            if (view !== webView) return
            val currentSession = session ?: return
            viewLifecycleOwner.lifecycleScope.launchUI {
                if (view !== webView) return@launchUI
                if (currentSession.signIn(httpUrl)) {
                    EhUtils.resetAccountSettings()
                    setResult(RESULT_OK, null)
                    finish()
                }
            }
        }
    }
}
