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
package com.hippo.util

import android.annotation.SuppressLint
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import com.hippo.ehviewer.EhApplication
import com.hippo.ehviewer.Settings

private const val MINIMUM_WEBVIEW_VERSION = 118
val webViewVersion = run {
    val context = EhApplication.application
    val uaVersion = runCatching {
        Regex("Chrome/(\\d+)")
            .find(WebSettings.getDefaultUserAgent(context))
            ?.groupValues
            ?.get(1)
            ?.toIntOrNull()
    }.getOrNull()
    val pkgVersion = WebViewCompat
        .getCurrentWebViewPackage(context)
        ?.versionName
        ?.substringBefore('.')
        ?.toIntOrNull()
    uaVersion ?: pkgVersion ?: MINIMUM_WEBVIEW_VERSION
}
val isWebViewOutdated = webViewVersion < MINIMUM_WEBVIEW_VERSION

@SuppressLint("SetJavaScriptEnabled")
fun WebView.setDefaultSettings() = settings.run {
    builtInZoomControls = true
    displayZoomControls = false
    javaScriptEnabled = true
    domStorageEnabled = true
    userAgentString = Settings.userAgent
}
