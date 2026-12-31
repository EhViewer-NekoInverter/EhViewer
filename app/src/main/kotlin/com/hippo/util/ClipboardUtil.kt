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
package com.hippo.util

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle
import android.view.textclassifier.TextClassifier
import androidx.core.content.ContextCompat
import com.hippo.ehviewer.R
import com.hippo.ehviewer.ui.MainActivity
import com.hippo.ehviewer.ui.SettingsActivity
import com.hippo.ehviewer.ui.scene.BaseScene

fun Context.getClipboardManager(): ClipboardManager = requireNotNull(ContextCompat.getSystemService(this, ClipboardManager::class.java))

@Suppress("UsePropertyAccessSyntax")
fun Context.addTextToClipboard(text: CharSequence?, isSensitive: Boolean) {
    getClipboardManager().apply {
        setPrimaryClip(
            ClipData.newPlainText(null, text).apply {
                if (isAtLeastT && isSensitive) {
                    description.extras = PersistableBundle().apply {
                        putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                    }
                }
            },
        )
    }
    if (this is MainActivity) {
        showTip(R.string.copied_to_clipboard, BaseScene.LENGTH_SHORT)
    } else if (this is SettingsActivity) {
        showTip(R.string.copied_to_clipboard, BaseScene.LENGTH_SHORT)
    }
}

fun ClipboardManager.getTextFromClipboard(context: Context): String? = primaryClip
    ?.getItemAt(0)
    ?.coerceToText(context)
    ?.toString()
    ?.takeIf(String::isNotEmpty)

fun ClipboardManager.getUrlFromClipboard(context: Context): String? {
    val description = primaryClipDescription
    // The clipboard has been classified and is surely not a link
    if (isAtLeastS &&
        description != null &&
        description.classificationStatus == ClipDescription.CLASSIFICATION_COMPLETE &&
        description.getConfidenceScore(TextClassifier.TYPE_URL) <= 0
    ) {
        return null
    }
    return getTextFromClipboard(context)
}
