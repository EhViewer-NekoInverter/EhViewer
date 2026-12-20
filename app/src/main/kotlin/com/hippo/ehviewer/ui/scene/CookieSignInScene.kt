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

import android.graphics.Paint
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.google.android.material.textfield.TextInputLayout
import com.hippo.ehviewer.R
import com.hippo.ehviewer.Settings
import com.hippo.ehviewer.client.EhCookieStore
import com.hippo.ehviewer.client.EhEngine
import com.hippo.ehviewer.client.EhUrl
import com.hippo.ehviewer.client.EhUtils
import com.hippo.ehviewer.client.exception.CloudflareBypassException
import com.hippo.network.StatusCodeException
import com.hippo.util.ExceptionUtils
import com.hippo.util.getClipboardManager
import com.hippo.util.getTextFromClipboard
import com.hippo.util.launchIO
import com.hippo.util.withUIContext
import java.util.Locale
import kotlinx.coroutines.Job
import okhttp3.Cookie

class CookieSignInScene : SolidScene() {
    private var progress: View? = null
    private var ipbMemberIdLayout: TextInputLayout? = null
    private var ipbPassHashLayout: TextInputLayout? = null
    private var ipbMemberId: EditText? = null
    private var ipbPassHash: EditText? = null
    private var signInJob: Job? = null

    override fun needShowLeftDrawer(): Boolean = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val view = inflater.inflate(R.layout.scene_cookie_sign_in, container, false)
        val loginForm = view.findViewById<View>(R.id.cookie_signin_form)
        progress = view.findViewById(R.id.progress)
        ipbMemberIdLayout = loginForm.findViewById<TextInputLayout>(R.id.ipb_member_id_layout).also {
            ipbMemberId = it.editText
        }
        ipbPassHashLayout = loginForm.findViewById<TextInputLayout>(R.id.ipb_pass_hash_layout).also {
            ipbPassHash = it.editText?.apply {
                setOnEditorActionListener { _, _, _ ->
                    enter()
                    true
                }
            }
        }
        loginForm.findViewById<View>(R.id.ok).setOnClickListener { enter() }
        loginForm.findViewById<TextView>(R.id.from_clipboard).apply {
            paintFlags = paintFlags or Paint.UNDERLINE_TEXT_FLAG or Paint.ANTI_ALIAS_FLAG
            setOnClickListener { fillCookiesFromClipboard() }
        }
        return view
    }

    override fun onDestroyView() {
        super.onDestroyView()
        progress = null
        ipbMemberIdLayout = null
        ipbPassHashLayout = null
        ipbMemberId = null
        ipbPassHash = null
        signInJob = null
    }

    private fun showProgress() {
        val view = progress ?: return
        if (view.isVisible) return
        view.apply {
            alpha = 0f
            isVisible = true
            animate().alpha(1f).setDuration(500).start()
        }
    }

    private fun hideProgress() {
        progress?.isVisible = false
    }

    fun enter() {
        if (signInJob?.isActive == true) return
        val memberIdField = ipbMemberId ?: return
        val passHashField = ipbPassHash ?: return
        val memberIdLayout = ipbMemberIdLayout ?: return
        val passHashLayout = ipbPassHashLayout ?: return
        val memberId = memberIdField.text.toString().trim()
        val passHash = passHashField.text.toString().trim()

        if (memberId.isEmpty()) {
            memberIdLayout.error = getString(R.string.text_is_empty)
            return
        }
        memberIdLayout.error = null
        if (passHash.isEmpty()) {
            passHashLayout.error = getString(R.string.text_is_empty)
            return
        }
        passHashLayout.error = null
        hideSoftInput()
        showProgress()

        signInJob = viewLifecycleOwner.lifecycleScope.launchIO {
            EhUtils.signOut()
            val result = runCatching {
                storeCookie(memberId, passHash)
                EhEngine.getProfile().also {
                    Settings.putDisplayName(it.displayName)
                    Settings.putAvatar(it.avatar)
                }
            }
            withUIContext {
                hideProgress()
                result.onSuccess {
                    ok()
                }.onFailure {
                    showResultErrorDialog(it)
                }
            }
        }
    }

    private fun ok() {
        setResult(RESULT_OK, null)
        finish()
    }

    private fun showResultErrorDialog(e: Throwable) {
        val isCloudflareError = e.cause is CloudflareBypassException || (e is StatusCodeException && e.responseCode == 403)
        val message = buildString {
            append(ExceptionUtils.getReadableString(e))
            append("\n\n")
            append(getString(R.string.sign_in_failed_tip))
            if (isCloudflareError) {
                append("\n\n")
                append(getString(R.string.sign_in_failed_tip_2))
            }
        }

        AlertDialog.Builder(requireContext())
            .setTitle(R.string.sign_in_failed)
            .setMessage(message)
            .setPositiveButton(R.string.get_it, null)
            .apply {
                if (isCloudflareError) {
                    setNegativeButton(R.string.ignore) { _, _ -> ok() }
                }
            }
            .show()
    }

    private suspend fun storeCookie(id: String, hash: String) {
        fun newCookie(name: String, value: String, domain: String): Cookie = Cookie.Builder().name(name).value(value)
            .domain(domain).expiresAt(Long.MAX_VALUE).build()
        EhCookieStore.addCookie(newCookie(EhCookieStore.KEY_IPB_MEMBER_ID, id, EhUrl.DOMAIN_E))
        EhCookieStore.addCookie(newCookie(EhCookieStore.KEY_IPB_MEMBER_ID, id, EhUrl.DOMAIN_EX))
        EhCookieStore.addCookie(newCookie(EhCookieStore.KEY_IPB_PASS_HASH, hash, EhUrl.DOMAIN_E))
        EhCookieStore.addCookie(newCookie(EhCookieStore.KEY_IPB_PASS_HASH, hash, EhUrl.DOMAIN_EX))
    }

    private fun fillCookiesFromClipboard() {
        val context = requireContext()
        fun showClipboardError() = showTip(R.string.from_clipboard_error, LENGTH_SHORT)
        hideSoftInput()

        val clipboardText = context.getClipboardManager().getTextFromClipboard(context)
        if (clipboardText.isNullOrBlank()) {
            showClipboardError()
            return
        }
        val kvs = when {
            clipboardText.contains(";") -> clipboardText.split(";")
            clipboardText.contains("\n") -> clipboardText.split("\n")
            else -> {
                showClipboardError()
                return
            }
        }.map { it.trim() }.filter { it.isNotEmpty() }
        val hasRequiredKeys = clipboardText.contains(EhCookieStore.KEY_IPB_MEMBER_ID) &&
            clipboardText.contains(EhCookieStore.KEY_IPB_PASS_HASH)
        if (!hasRequiredKeys || kvs.size < 2) {
            showClipboardError()
            return
        }

        try {
            kvs.forEach { entry ->
                val kv = when {
                    entry.contains("=") -> entry.split("=")
                    entry.contains(":") -> entry.split(":")
                    else -> return@forEach
                }
                if (kv.size != 2) return@forEach

                val key = kv[0].trim().lowercase(Locale.getDefault())
                val value = kv[1].trim().replace(Regex("[^a-zA-Z0-9\\-_.~]"), "")
                when (key) {
                    EhCookieStore.KEY_IPB_MEMBER_ID -> ipbMemberId?.setText(value)
                    EhCookieStore.KEY_IPB_PASS_HASH -> ipbPassHash?.setText(value)
                }
            }
            enter()
        } catch (e: Exception) {
            ExceptionUtils.throwIfFatal(e)
            Log.e("CookieSignInScene", "Error", e)
            showClipboardError()
        }
    }
}
