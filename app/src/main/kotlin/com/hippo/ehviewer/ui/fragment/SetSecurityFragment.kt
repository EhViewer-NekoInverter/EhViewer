/*
 * Copyright 2022 Moedog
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

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import androidx.biometric.BiometricManager
import androidx.core.view.isVisible
import com.hippo.ehviewer.R
import com.hippo.ehviewer.Settings
import com.hippo.widget.lockpattern.LockPatternUtils
import com.hippo.widget.lockpattern.LockPatternView

class SetSecurityFragment : BaseFragment() {
    private var patternView: LockPatternView? = null
    private var fingerprint: CheckBox? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val view = inflater.inflate(R.layout.activity_set_security, container, false)
        val patternView = view.findViewById<LockPatternView>(R.id.pattern_view)
        val cancel = view.findViewById<View>(R.id.cancel)
        val set = view.findViewById<View>(R.id.set)
        val fingerprint = view.findViewById<CheckBox>(R.id.fingerprint_checkbox)
        this.patternView = patternView
        this.fingerprint = fingerprint

        val pattern = Settings.security
        if (!pattern.isNullOrEmpty()) {
            patternView.setPattern(
                LockPatternView.DisplayMode.Correct,
                LockPatternUtils.stringToPattern(pattern),
            )
        }
        if (BiometricManager.from(requireContext()).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS) {
            fingerprint.isVisible = true
            fingerprint.isChecked = Settings.enableFingerprint
        }
        cancel.setOnClickListener { requireActivity().onBackPressedDispatcher.onBackPressed() }
        set.setOnClickListener {
            val security = if (patternView.cellSize <= 1) "" else patternView.patternString
            Settings.putSecurity(security)
            Settings.putEnableFingerprint(
                fingerprint.isVisible &&
                    fingerprint.isChecked &&
                    security.isNotEmpty(),
            )
            requireActivity().onBackPressedDispatcher.onBackPressed()
        }
        return view
    }

    override fun onDestroyView() {
        super.onDestroyView()
        patternView = null
        fingerprint = null
    }

    override val fragmentTitle: Int
        get() = R.string.set_pattern_protection
}
