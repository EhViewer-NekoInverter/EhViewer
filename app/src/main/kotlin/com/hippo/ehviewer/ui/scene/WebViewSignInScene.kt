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
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.lifecycle.lifecycleScope
import com.hippo.ehviewer.client.EhCookieStore
import com.hippo.ehviewer.client.EhUrl
import com.hippo.ehviewer.client.EhUtils
import com.hippo.ehviewer.util.setDefaultSettings
import com.hippo.ehviewer.widget.DialogWebChromeClient
import com.hippo.util.launchUI
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import rikka.core.res.resolveColor

class WebViewSignInScene : SolidScene() {
    private var webView: WebView? = null

    override fun needShowLeftDrawer(): Boolean = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = WebView(requireContext()).apply {
        setBackgroundColor(theme.resolveColor(android.R.attr.colorBackground))
        setDefaultSettings()
        webChromeClient = DialogWebChromeClient(context)
        webView = this
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        viewLifecycleOwner.lifecycleScope.launchUI {
            val session = EhCookieStore.loadForWebView(EhUrl.URL_SIGN_IN) { false }
            webView?.webViewClient = LoginWebViewClient(session)
            webView?.loadUrl(EhUrl.URL_SIGN_IN)
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        webView?.destroy()
        webView = null
    }

    private inner class LoginWebViewClient(private val session: EhCookieStore.WebViewSession) : WebViewClient() {
        override fun onPageFinished(view: WebView, url: String) {
            val httpUrl = url.toHttpUrlOrNull() ?: return
            if (view !== webView) return
            viewLifecycleOwner.lifecycleScope.launchUI {
                if (session.signIn(httpUrl)) {
                    EhUtils.resetAccountSettings()
                    setResult(RESULT_OK, null)
                    finish()
                }
            }
        }
    }
}
