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
package com.hippo.ehviewer.ui.dialog

import android.content.MutableContextWrapper
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.hippo.ehviewer.EhApplication
import com.hippo.yorozuya.LayoutUtils
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Request

internal suspend fun showManualVerification(request: Request, call: Call, browser: WebView, awaitVerification: suspend () -> Boolean): Boolean {
    val url = request.url
    if (!url.isHttps || url.username.isNotEmpty() || url.password.isNotEmpty()) return false
    val activity = EhApplication.application.topActivity ?: return false
    if (!activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) || activity.isFinishing || call.isCanceled()) return false

    val result = CompletableDeferred<Boolean>()
    val browserContext = browser.context as MutableContextWrapper
    val backgroundContext = browserContext.baseContext
    val container = FrameLayout(activity)
    val dialog = AlertDialog.Builder(activity)
        .setTitle(url.host)
        .setView(container)
        .setNegativeButton(android.R.string.cancel) { _, _ -> result.complete(false) }
        .setOnCancelListener { result.complete(false) }
        .create()
    val observer = LifecycleEventObserver { _, event ->
        if (event == Lifecycle.Event.ON_STOP) result.complete(false)
    }
    try {
        browserContext.baseContext = activity
        val height = minOf(360f, activity.resources.configuration.screenHeightDp * 0.55f)
        container.addView(browser, FrameLayout.LayoutParams.MATCH_PARENT, LayoutUtils.dpToPx(activity, height))
        activity.lifecycle.addObserver(observer)
        dialog.setCanceledOnTouchOutside(false)
        dialog.show()
        return withTimeoutOrNull(120_000L.milliseconds) {
            val verification = launch { result.complete(awaitVerification()) }
            val cancellation = launch {
                while (!call.isCanceled()) delay(500L.milliseconds)
                result.complete(false)
            }
            try {
                result.await()
            } finally {
                verification.cancel()
                cancellation.cancel()
            }
        } ?: false
    } finally {
        activity.lifecycle.removeObserver(observer)
        dialog.dismiss()
        container.removeView(browser)
        browserContext.baseContext = backgroundContext
    }
}
