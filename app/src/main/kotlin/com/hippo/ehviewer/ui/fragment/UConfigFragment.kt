/*
 * Copyright 2022 Tarsin Norbin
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
package com.hippo.ehviewer.ui.fragment

import android.graphics.Bitmap
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import androidx.core.view.MenuProvider
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.google.android.material.progressindicator.CircularProgressIndicator
import com.hippo.ehviewer.R
import com.hippo.ehviewer.client.EhCookieStore
import com.hippo.ehviewer.client.EhUrl
import com.hippo.ehviewer.ui.scene.BaseScene
import com.hippo.ehviewer.widget.DialogWebChromeClient
import com.hippo.util.launchUI
import com.hippo.util.setDefaultSettings
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.core.res.resolveColor

class UConfigFragment : BaseFragment() {
    private val url = EhUrl.uConfigUrl
    private var webView: WebView? = null
    private var progress: CircularProgressIndicator? = null
    private var loaded = false
    private var session: EhCookieStore.WebViewSession? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val view = inflater.inflate(R.layout.activity_webview, container, false)
        configureWebView(view.findViewById(R.id.webview))
        progress = view.findViewById(R.id.progress)
        return view
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        webView?.let(::loadPage)
        showTip(R.string.apply_tip, BaseScene.LENGTH_LONG)
        requireActivity().addMenuProvider(
            object : MenuProvider {
                override fun onCreateMenu(menu: Menu, menuInflater: MenuInflater) {
                    menuInflater.inflate(R.menu.activity_u_config, menu)
                }

                override fun onMenuItemSelected(menuItem: MenuItem): Boolean {
                    if (menuItem.itemId == R.id.action_apply) {
                        if (loaded) apply()
                        return true
                    }
                    return false
                }
            },
            viewLifecycleOwner,
            Lifecycle.State.RESUMED,
        )
    }

    private fun configureWebView(browser: WebView) {
        webView = browser.apply {
            setBackgroundColor(context.theme.resolveColor(android.R.attr.colorBackground))
            setDefaultSettings()
            webViewClient = UConfigWebViewClient()
            webChromeClient = DialogWebChromeClient(context)
        }
    }

    private fun loadPage(browser: WebView) {
        loaded = false
        progress?.isVisible = true
        viewLifecycleOwner.lifecycleScope.launchUI {
            session?.saveSettings()
            val current = EhCookieStore.loadForWebView(url)
            if (webView === browser) {
                session = current
                browser.loadUrl(url)
            }
        }
    }

    private fun destroyWebView(browser: WebView) {
        if (webView === browser) webView = null
        (browser.parent as? ViewGroup)?.removeView(browser)
        browser.destroy()
    }

    private fun apply() {
        webView?.loadUrl("javascript: document.getElementById('apply').children[0].click();")
    }

    override fun onDestroyView() {
        session?.let { current ->
            lifecycleScope.launch(start = CoroutineStart.UNDISPATCHED) {
                withContext(NonCancellable) { current.saveSettings() }
            }
        }
        session = null
        loaded = false
        webView?.let(::destroyWebView)
        progress = null
        super.onDestroyView()
    }

    override val fragmentTitle: Int
        get() = R.string.u_config

    private inner class UConfigWebViewClient : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = // Never load other urls
            true

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            if (webView !== view) return
            progress?.isVisible = true
            loaded = false
        }

        override fun onPageFinished(view: WebView, url: String) {
            if (webView !== view) return
            progress?.isVisible = false
            loaded = true
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            val parent = view.parent as? FrameLayout
            val wasCurrent = webView === view
            destroyWebView(view)
            if (wasCurrent) {
                loaded = false
                progress?.isVisible = false
                if (parent != null) {
                    val retry = Button(parent.context).apply {
                        setText(R.string.refresh)
                        setOnClickListener { button ->
                            parent.removeView(button)
                            val browser = WebView(parent.context).apply { id = R.id.webview }
                            configureWebView(browser)
                            parent.addView(browser, 0, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                            loadPage(browser)
                        }
                    }
                    parent.addView(retry, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
                }
            }
            return true
        }
    }
}
