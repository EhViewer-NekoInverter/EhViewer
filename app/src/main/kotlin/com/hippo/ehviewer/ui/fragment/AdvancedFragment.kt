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

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.net.toUri
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.lifecycleScope
import androidx.preference.Preference
import com.hippo.ehviewer.AppConfig
import com.hippo.ehviewer.AppLocale
import com.hippo.ehviewer.BuildConfig
import com.hippo.ehviewer.EhDB
import com.hippo.ehviewer.GetText
import com.hippo.ehviewer.R
import com.hippo.ehviewer.Settings as AppSettings
import com.hippo.ehviewer.client.EhClient
import com.hippo.ehviewer.client.EhRequest
import com.hippo.ehviewer.client.data.FavListUrlBuilder
import com.hippo.ehviewer.client.parser.FavoritesParser
import com.hippo.ehviewer.ui.scene.BaseScene
import com.hippo.util.ExceptionUtils
import com.hippo.util.LogCat
import com.hippo.util.ReadableTime
import com.hippo.util.isAtLeastS
import com.hippo.util.launchIO
import com.hippo.util.withUIContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.ceil
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class AdvancedFragment : BasePreferenceFragment() {
    private val exportLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        uri ?: return@registerForActivityResult
        grantSelfUriPermission(uri, Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        try {
            val alertDialog = AlertDialog.Builder(requireActivity())
                .setCancelable(false)
                .setView(R.layout.preference_dialog_task)
                .show()
            lifecycleScope.launchIO {
                val success = EhDB.exportDB(requireActivity(), uri)
                withUIContext {
                    if (alertDialog.isShowing) {
                        alertDialog.dismiss()
                    }
                    showTip(
                        if (success) {
                            GetText.getString(R.string.settings_advanced_export_data_to, uri.toString())
                        } else {
                            GetText.getString(R.string.settings_advanced_export_data_failed)
                        },
                        BaseScene.LENGTH_SHORT,
                    )
                }
            }
        } catch (_: Exception) {
            showTip(R.string.settings_advanced_export_data_failed, BaseScene.LENGTH_SHORT)
        }
    }

    private val dumpLogcatLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        uri ?: return@registerForActivityResult
        grantSelfUriPermission(uri, Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        try {
            val zipFile = File(AppConfig.externalTempDir, "logs.zip")
            zipFile.delete()
            val files = buildList {
                AppConfig.externalParseErrorDir?.listFiles()?.let(::addAll)
                AppConfig.externalCrashDir?.listFiles()?.let(::addAll)
            }
            var finished = false
            try {
                ZipOutputStream(FileOutputStream(zipFile).buffered()).use { out ->
                    for (file in files) {
                        if (!file.isFile) continue
                        try {
                            FileInputStream(file).buffered().use { origin ->
                                out.putNextEntry(ZipEntry(file.name))
                                origin.copyTo(out)
                            }
                        } catch (e: Exception) {
                            Log.e(TAG, "Error", e)
                        }
                    }
                    out.putNextEntry(ZipEntry("logcat-${ReadableTime.getFilenamableTime()}.txt"))
                    LogCat.save(out)
                    out.closeEntry()
                }
                FileInputStream(zipFile).use { input ->
                    requireActivity().contentResolver.openOutputStream(uri)?.use(input::copyTo)
                }
                finished = true
            } catch (e: Exception) {
                Log.e(TAG, "Error", e)
            }
            if (!finished) {
                finished = LogCat.save(requireActivity().contentResolver.openOutputStream(uri))
            }
            showTip(
                if (finished) {
                    getString(R.string.settings_advanced_dump_logcat_to, uri.toString())
                } else {
                    getString(R.string.settings_advanced_dump_logcat_failed)
                },
                BaseScene.LENGTH_SHORT,
            )
        } catch (_: Exception) {
            showTip(
                getString(R.string.settings_advanced_dump_logcat_failed),
                BaseScene.LENGTH_SHORT,
            )
        }
    }

    private val importDataLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        uri ?: return@registerForActivityResult
        grantSelfUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            val alertDialog = AlertDialog.Builder(requireActivity())
                .setCancelable(false)
                .setView(R.layout.preference_dialog_task)
                .show()
            lifecycleScope.launchIO {
                val error = EhDB.importDB(requireActivity(), uri)
                withUIContext {
                    if (alertDialog.isShowing) {
                        alertDialog.dismiss()
                    }
                    showTip(
                        error ?: getString(R.string.settings_advanced_import_data_successfully),
                        BaseScene.LENGTH_SHORT,
                    )
                }
            }
        } catch (e: Exception) {
            showTip(e.localizedMessage, BaseScene.LENGTH_SHORT)
        }
    }

    private var favTotal = 0
    private var favIndex = 0

    private fun grantSelfUriPermission(uri: Uri, flags: Int) {
        try {
            // grantUriPermission might throw RemoteException on MIUI
            requireActivity().grantUriPermission(BuildConfig.APPLICATION_ID, uri, flags)
        } catch (e: Exception) {
            ExceptionUtils.throwIfFatal(e)
            Log.e(TAG, "Error", e)
        }
    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        addPreferencesFromResource(R.xml.advanced_settings)
        findPreference<Preference>(KEY_OPEN_BY_DEFAULT)?.let {
            if (isAtLeastS) {
                it.onPreferenceClickListener = this
            } else {
                it.isVisible = false
            }
        }
        findPreference<Preference>(KEY_DUMP_LOGCAT)?.onPreferenceClickListener = this
        findPreference<Preference>(KEY_IMPORT_DATA)?.onPreferenceClickListener = this
        findPreference<Preference>(KEY_EXPORT_DATA)?.onPreferenceClickListener = this
        findPreference<Preference>(KEY_BACKUP_FAVORITE)?.onPreferenceClickListener = this
        findPreference<Preference>(AppSettings.KEY_APP_LANGUAGE)?.onPreferenceChangeListener = this
    }

    override fun onPreferenceClick(preference: Preference): Boolean = when (preference.key) {
        KEY_DUMP_LOGCAT -> {
            launchSafely { dumpLogcatLauncher.launch("log-${ReadableTime.getFilenamableTime()}.zip") }
            true
        }
        KEY_IMPORT_DATA -> {
            launchSafely { importDataLauncher.launch(arrayOf("*/*")) }
            true
        }
        KEY_EXPORT_DATA -> {
            launchSafely { exportLauncher.launch("${ReadableTime.getFilenamableTime()}.db") }
            true
        }
        KEY_BACKUP_FAVORITE -> {
            try {
                backupFavorite()
            } catch (e: Exception) {
                ExceptionUtils.throwIfFatal(e)
                showTip(R.string.settings_advanced_backup_favorite_failed, BaseScene.LENGTH_SHORT)
            }
            true
        }
        KEY_OPEN_BY_DEFAULT -> {
            val uri = "package:${requireContext().packageName}".toUri()
            try {
                @SuppressLint("InlinedApi")
                startActivity(Intent(Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS, uri))
            } catch (_: Throwable) {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri))
            }
            true
        }
        else -> false
    }

    private inline fun launchSafely(action: () -> Unit) {
        try {
            action()
        } catch (e: Throwable) {
            ExceptionUtils.throwIfFatal(e)
            showTip(R.string.error_cant_find_activity, BaseScene.LENGTH_SHORT)
        }
    }

    private fun backupFavorite() {
        val favListUrlBuilder = FavListUrlBuilder()
        favTotal = 0
        favIndex = 1
        val request = EhRequest().apply {
            setMethod(EhClient.METHOD_GET_FAVORITES)
            setCallback(object : EhClient.Callback<FavoritesParser.Result> {
                override fun onSuccess(result: FavoritesParser.Result) {
                    try {
                        if (result.galleryInfoList.isEmpty()) {
                            showTip(
                                R.string.settings_advanced_backup_favorite_nothing,
                                BaseScene.LENGTH_SHORT,
                            )
                            return
                        }
                        if (favTotal == 0) {
                            val totalFav = result.countArray.take(10).sum()
                            favTotal = ceil(totalFav.toDouble() / result.galleryInfoList.size).toInt()
                        }
                        val status = "($favIndex/$favTotal)"
                        showTip(
                            GetText.getString(R.string.settings_advanced_backup_favorite_start, status),
                            BaseScene.LENGTH_SHORT,
                        )
                        Log.d("LocalFavorites", "now backup page $status")
                        viewLifecycleOwner.lifecycleScope.launchIO {
                            EhDB.putLocalFavorites(result.galleryInfoList)
                        }
                        if (result.next != null) {
                            favIndex++
                            favListUrlBuilder.setIndex(result.next, true)
                            setArgs(favListUrlBuilder.build())
                            viewLifecycleOwner.lifecycleScope.launch {
                                delay((AppSettings.downloadDelay.toLong() + 100L).milliseconds)
                                enqueue(this@AdvancedFragment)
                            }
                        } else {
                            showTip(
                                R.string.settings_advanced_backup_favorite_success,
                                BaseScene.LENGTH_SHORT,
                            )
                        }
                    } catch (_: Exception) {
                        showTip(
                            R.string.settings_advanced_backup_favorite_failed,
                            BaseScene.LENGTH_SHORT,
                        )
                    }
                }

                override fun onFailure(e: Exception) {
                    showTip(R.string.settings_advanced_backup_favorite_failed, BaseScene.LENGTH_SHORT)
                }

                override fun onCancel() {
                    showTip(R.string.settings_advanced_backup_favorite_failed, BaseScene.LENGTH_SHORT)
                }
            })
            setArgs(favListUrlBuilder.build())
        }
        request.enqueue(viewLifecycleOwner.lifecycleScope)
    }

    override fun onPreferenceChange(preference: Preference, newValue: Any): Boolean {
        if (preference.key != AppSettings.KEY_APP_LANGUAGE) return false
        // The new value isn't saved yet, so it has to be passed on
        AppLocale.apply(requireContext().applicationContext, newValue as String)
        AppCompatDelegate.setApplicationLocales(
            if (newValue == "system") {
                LocaleListCompat.getEmptyLocaleList()
            } else {
                LocaleListCompat.forLanguageTags(newValue)
            },
        )
        return true
    }

    override val fragmentTitle: Int
        get() = R.string.settings_advanced

    companion object {
        private val TAG = AdvancedFragment::class.java.simpleName
        private const val KEY_DUMP_LOGCAT = "dump_logcat"
        private const val KEY_IMPORT_DATA = "import_data"
        private const val KEY_EXPORT_DATA = "export_data"
        private const val KEY_OPEN_BY_DEFAULT = "open_by_default"
        private const val KEY_BACKUP_FAVORITE = "backup_favorite"
    }
}
