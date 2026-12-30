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
package com.hippo.ehviewer.ui.fragment

import android.app.Activity
import android.content.res.Configuration
import android.os.Bundle
import android.util.Log
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatDelegate
import androidx.lifecycle.lifecycleScope
import androidx.preference.Preference
import com.hippo.ehviewer.EhApplication
import com.hippo.ehviewer.R
import com.hippo.ehviewer.Settings
import com.hippo.ehviewer.client.EhCookieStore
import com.hippo.ehviewer.client.EhEngine
import com.hippo.ehviewer.client.EhTagDatabase
import com.hippo.util.launchNonCancellable
import kotlinx.coroutines.launch

class EhFragment : BasePreferenceFragment() {
    private lateinit var detailSize: Preference
    private lateinit var listThumbSize: Preference
    private lateinit var thumbSize: Preference
    private lateinit var thumbShowTitle: Preference

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        lifecycleScope.launch {
            createPreferences(EhCookieStore.hasSignedIn())
        }
    }

    private fun createPreferences(signedIn: Boolean) {
        addPreferencesFromResource(R.xml.eh_settings)
        if (!signedIn) {
            Settings.SIGN_IN_REQUIRED.forEach { key -> findPreference<Preference>(key)?.isVisible = false }
        }
        val account = findPreference<Preference>(Settings.KEY_ACCOUNT)
        val gallerySite = findPreference<Preference>(Settings.KEY_GALLERY_SITE)
        val theme = findPreference<Preference>(Settings.KEY_THEME)
        val blackDarkTheme = findPreference<Preference>(Settings.KEY_BLACK_DARK_THEME)
        val listMode = findPreference<Preference>(Settings.KEY_LIST_MODE)
        val showTagTranslations = findPreference<Preference>(Settings.KEY_SHOW_TAG_TRANSLATIONS)
        val tagTranslationsSource = findPreference<Preference>(Settings.KEY_TAG_TRANSLATIONS_SOURCE)
        detailSize = requireNotNull(findPreference(Settings.KEY_DETAIL_SIZE))
        listThumbSize = requireNotNull(findPreference(Settings.KEY_LIST_THUMB_SIZE))
        thumbSize = requireNotNull(findPreference(Settings.KEY_THUMB_SIZE))
        thumbShowTitle = requireNotNull(findPreference(Settings.KEY_THUMB_SHOW_TITLE))

        gallerySite?.onPreferenceChangeListener = this
        theme?.onPreferenceChangeListener = this
        blackDarkTheme?.onPreferenceChangeListener = this
        listMode?.onPreferenceChangeListener = this
        showTagTranslations?.onPreferenceChangeListener = this
        detailSize.onPreferenceChangeListener = this
        listThumbSize.onPreferenceChangeListener = this
        thumbSize.onPreferenceChangeListener = this
        thumbShowTitle.onPreferenceChangeListener = this
        val displayName = Settings.displayName
        if (signedIn || displayName != null) {
            account?.summary = displayName.orEmpty()
        }
        if (!EhTagDatabase.isTranslatable(requireActivity())) {
            if (!Settings.showTagTranslations && showTagTranslations != null) {
                preferenceScreen.removePreference(showTagTranslations)
            }
            tagTranslationsSource?.let(preferenceScreen::removePreference)
        }
        updateListPreference(Settings.listMode)
    }

    override fun onPreferenceChange(preference: Preference, newValue: Any): Boolean {
        when (preference.key) {
            Settings.KEY_THEME -> {
                AppCompatDelegate.setDefaultNightMode((newValue as String).toInt())
                requireActivity().recreate()
            }
            Settings.KEY_BLACK_DARK_THEME -> {
                if (requireActivity().resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_YES > 0) {
                    EhApplication.application.recreateAllActivity()
                }
            }
            Settings.KEY_GALLERY_SITE -> {
                requireActivity().setResult(Activity.RESULT_OK)
                lifecycleScope.launchNonCancellable {
                    runCatching {
                        EhEngine.getUConfig()
                    }.onFailure {
                        Log.e("EhFragment", "Error", it)
                    }
                }
            }
            Settings.KEY_LIST_MODE -> {
                updateListPreference((newValue as String).toInt())
                requireActivity().setResult(Activity.RESULT_OK)
            }
            Settings.KEY_DETAIL_SIZE,
            Settings.KEY_LIST_THUMB_SIZE,
            Settings.KEY_THUMB_SIZE,
            Settings.KEY_THUMB_SHOW_TITLE,
            -> requireActivity().setResult(Activity.RESULT_OK)
            Settings.KEY_SHOW_TAG_TRANSLATIONS -> {
                if (newValue == true) {
                    lifecycleScope.launchNonCancellable { EhTagDatabase.update(true) }
                }
            }
        }
        return true
    }

    @get:StringRes
    override val fragmentTitle: Int
        get() = R.string.settings_eh

    private fun updateListPreference(newValue: Int) {
        val isDetailMode = newValue == 0
        detailSize.isVisible = isDetailMode
        listThumbSize.isVisible = isDetailMode
        thumbSize.isVisible = !isDetailMode
        thumbShowTitle.isVisible = !isDetailMode
    }
}
