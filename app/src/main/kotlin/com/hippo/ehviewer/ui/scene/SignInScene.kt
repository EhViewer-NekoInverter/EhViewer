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
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.google.android.material.textfield.TextInputLayout
import com.hippo.ehviewer.R
import com.hippo.ehviewer.Settings
import com.hippo.ehviewer.UrlOpener
import com.hippo.ehviewer.client.EhCookieStore
import com.hippo.ehviewer.client.EhEngine
import com.hippo.ehviewer.client.EhUrl
import com.hippo.ehviewer.client.EhUtils
import com.hippo.scene.Announcer
import com.hippo.util.ExceptionUtils
import com.hippo.util.launchIO
import com.hippo.util.runSuspendCatching
import com.hippo.util.withUIContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class SignInScene : SolidScene() {
    private var progress: View? = null
    private var usernameLayout: TextInputLayout? = null
    private var passwordLayout: TextInputLayout? = null
    private var usernameField: EditText? = null
    private var passwordField: EditText? = null
    private var signInJob: Job? = null

    override fun needShowLeftDrawer(): Boolean = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val view = inflater.inflate(R.layout.scene_login, container, false)
        val loginForm = view.findViewById<View>(R.id.login_form)
        progress = view.findViewById(R.id.progress)
        usernameLayout = loginForm.findViewById<TextInputLayout>(R.id.username_layout).also {
            usernameField = it.editText
        }
        passwordLayout = loginForm.findViewById<TextInputLayout>(R.id.password_layout).also {
            passwordField = it.editText?.apply {
                setOnEditorActionListener { _, actionId, _ ->
                    if (actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_NULL) {
                        signIn()
                        true
                    } else {
                        false
                    }
                }
            }
        }
        loginForm.findViewById<View>(R.id.register).setOnClickListener {
            mainActivity?.let { UrlOpener.openUrl(it, EhUrl.URL_REGISTER, false) }
        }
        loginForm.findViewById<View>(R.id.sign_in).setOnClickListener { signIn() }
        loginForm.findViewById<TextView>(R.id.sign_in_via_webview).apply {
            paintFlags = paintFlags or Paint.UNDERLINE_TEXT_FLAG or Paint.ANTI_ALIAS_FLAG
            setOnClickListener {
                startScene(
                    Announcer(
                        WebViewSignInScene::class.java,
                        requestFrom = this@SignInScene,
                        requestCode = REQUEST_CODE_WEBVIEW,
                    ),
                )
            }
        }
        loginForm.findViewById<TextView>(R.id.sign_in_via_cookies).apply {
            paintFlags = paintFlags or Paint.UNDERLINE_TEXT_FLAG or Paint.ANTI_ALIAS_FLAG
            setOnClickListener {
                startScene(
                    Announcer(
                        CookieSignInScene::class.java,
                        requestFrom = this@SignInScene,
                        requestCode = REQUEST_CODE_COOKIE,
                    ),
                )
            }
        }
        loginForm.findViewById<TextView>(R.id.tourist_mode).apply {
            paintFlags = paintFlags or Paint.UNDERLINE_TEXT_FLAG or Paint.ANTI_ALIAS_FLAG
            setOnClickListener {
                lifecycleScope.launchIO {
                    EhUtils.signOut()
                    // Set gallery size SITE_E if skip sign in
                    Settings.putGallerySite(EhUrl.SITE_E)
                    Settings.putSelectSite(false)
                    finishSignIn(false)
                }
            }
        }
        return view
    }

    override fun onDestroyView() {
        super.onDestroyView()
        progress = null
        usernameLayout = null
        passwordLayout = null
        usernameField = null
        passwordField = null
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

    override fun onSceneResult(requestCode: Int, resultCode: Int, data: Bundle?) {
        when (requestCode) {
            REQUEST_CODE_WEBVIEW -> if (resultCode == RESULT_OK) getProfile()
            REQUEST_CODE_COOKIE -> if (resultCode == RESULT_OK) finishSignIn()
            else -> super.onSceneResult(requestCode, resultCode, data)
        }
    }

    private fun signIn() {
        if (signInJob?.isActive == true) return
        val userField = usernameField ?: return
        val passField = passwordField ?: return
        val userLayout = usernameLayout ?: return
        val passLayout = passwordLayout ?: return
        val username = userField.text.toString()
        val password = passField.text.toString()
        if (username.isEmpty()) {
            userLayout.error = getString(R.string.error_username_cannot_empty)
            return
        }
        userLayout.error = null
        if (password.isEmpty()) {
            passLayout.error = getString(R.string.error_password_cannot_empty)
            return
        }
        passLayout.error = null
        hideSoftInput()
        showProgress()
        signInJob = viewLifecycleOwner.lifecycleScope.launchIO {
            EhUtils.signOut()
            runCatching {
                EhEngine.signIn(username, password)
            }.onFailure {
                withUIContext {
                    hideProgress()
                    showResultErrorDialog(it)
                }
            }.onSuccess {
                getProfile()
            }
        }
    }

    private fun getProfile() {
        lifecycleScope.launchIO {
            withUIContext { showProgress() }
            runCatching {
                EhEngine.getProfile().run {
                    Settings.putDisplayName(displayName)
                    Settings.putAvatar(avatar)
                }
            }.onFailure {
                withUIContext {
                    hideProgress()
                    showResultErrorDialog(it)
                }
            }.onSuccess {
                finishSignIn()
            }
        }
    }

    private fun finishSignIn(signedIn: Boolean = true) {
        lifecycleScope.launchIO {
            withUIContext { showProgress() }
            if (signedIn) {
                runCatching {
                    // For the `star` cookie, https://github.com/Ehviewer-Overhauled/Ehviewer/issues/873
                    EhEngine.getNews(false)
                    EhCookieStore.copyCookie(EhUrl.DOMAIN_E, EhUrl.DOMAIN_EX, EhCookieStore.KEY_STAR)

                    // Get cookies for image limits
                    launch {
                        runSuspendCatching { EhEngine.getUConfig(EhUrl.URL_UCONFIG_E) }.onFailure {
                            Log.w("SignInScene", "Unable to load image limit cookies", it)
                        }
                    }

                    // Sad panda check
                    EhEngine.getUConfig(EhUrl.URL_UCONFIG_EX)
                }.onFailure {
                    Settings.putGallerySite(EhUrl.SITE_E)
                    Settings.putSelectSite(false)
                }
            }
            withUIContext {
                Settings.putNeedSignIn(false)
                updateAvatar()
                if (mainActivity != null) {
                    startSceneForCheckStep(CHECK_STEP_SIGN_IN, arguments)
                }
                finish()
            }
        }
    }

    private fun showResultErrorDialog(e: Throwable) {
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.sign_in_failed)
            .setMessage("${ExceptionUtils.getReadableString(e)}\n\n${getString(R.string.sign_in_failed_tip)}")
            .setPositiveButton(R.string.get_it, null)
            .show()
    }

    companion object {
        private const val REQUEST_CODE_COOKIE = 0
        private const val REQUEST_CODE_WEBVIEW = 1
    }
}
