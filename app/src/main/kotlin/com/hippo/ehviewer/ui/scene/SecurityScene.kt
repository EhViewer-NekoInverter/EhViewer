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
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import com.hippo.ehviewer.R
import com.hippo.ehviewer.Settings
import com.hippo.widget.lockpattern.LockPatternUtils
import com.hippo.widget.lockpattern.LockPatternView
import com.hippo.widget.lockpattern.LockPatternView.OnPatternListener
import java.util.concurrent.Executors

class SecurityScene :
    SolidScene(),
    OnPatternListener {
    private var patternView: LockPatternView? = null
    private lateinit var promptInfo: BiometricPrompt.PromptInfo
    private lateinit var biometricPrompt: BiometricPrompt
    private var canAuthenticate = false
    private var retryTimes = 0

    override fun needShowLeftDrawer(): Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        retryTimes = savedInstanceState?.getInt(KEY_RETRY_TIMES) ?: MAX_RETRY_TIMES

        canAuthenticate = Settings.enableFingerprint &&
            BiometricManager.from(requireContext()).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS
        biometricPrompt = BiometricPrompt(
            this,
            Executors.newSingleThreadExecutor(),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    startSceneForCheckStep(CHECK_STEP_SECURITY, arguments)
                    finish()
                }
            },
        )
        promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(getString(R.string.app_name))
            .setNegativeButtonText(getString(android.R.string.cancel))
            .setConfirmationRequired(false)
            .build()
    }

    override fun onResume() {
        super.onResume()
        if (canAuthenticate) {
            startBiometricPrompt()
        }
    }

    private fun startBiometricPrompt() {
        biometricPrompt.authenticate(promptInfo)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_RETRY_TIMES, retryTimes)
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val view = inflater.inflate(R.layout.scene_security, container, false)
        if (canAuthenticate) {
            view.setOnClickListener { startBiometricPrompt() }
        }
        patternView = view.findViewById<LockPatternView>(R.id.pattern_view).apply {
            setOnPatternListener(this@SecurityScene)
        }
        return view
    }

    override fun onDestroyView() {
        super.onDestroyView()
        patternView = null
    }

    override fun onPatternStart() {}
    override fun onPatternCleared() {}
    override fun onPatternCellAdded(pattern: List<LockPatternView.Cell>) {}

    override fun onPatternDetected(pattern: List<LockPatternView.Cell>) {
        mainActivity ?: return
        val view = patternView ?: return
        if (LockPatternUtils.patternToString(pattern) == Settings.security) {
            startSceneForCheckStep(CHECK_STEP_SECURITY, arguments)
            finish()
        } else {
            view.setDisplayMode(LockPatternView.DisplayMode.Wrong)
            retryTimes--
            if (retryTimes <= 0) {
                finish()
            }
        }
    }

    companion object {
        private const val KEY_RETRY_TIMES = "retry_times"
        private const val MAX_RETRY_TIMES = 5
    }
}
