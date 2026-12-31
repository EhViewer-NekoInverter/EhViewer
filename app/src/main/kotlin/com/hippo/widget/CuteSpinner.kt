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

package com.hippo.widget

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Resources
import android.util.AttributeSet
import android.widget.ArrayAdapter
import androidx.appcompat.widget.AppCompatSpinner
import com.hippo.ehviewer.R

// AppCompatSpinner uses this sentinel to read the mode from the theme or XML.
private const val MODE_THEME = -1

open class CuteSpinner @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = androidx.appcompat.R.attr.spinnerStyle,
    mode: Int = MODE_THEME,
    popupTheme: Resources.Theme? = null,
) : AppCompatSpinner(context, attrs, defStyleAttr, mode, popupTheme) {

    init {
        applyEntries(context, attrs, defStyleAttr)
    }

    @SuppressLint("CustomViewStyleable")
    private fun applyEntries(context: Context, attrs: AttributeSet?, defStyleAttr: Int) {
        val attributes = context.obtainStyledAttributes(attrs, androidx.appcompat.R.styleable.Spinner, defStyleAttr, 0)
        try {
            val entries = attributes.getTextArray(androidx.appcompat.R.styleable.Spinner_android_entries)
            if (entries != null) {
                val adapter = ArrayAdapter(context, R.layout.item_cute_spinner_item, entries)
                adapter.setDropDownViewResource(androidx.appcompat.R.layout.support_simple_spinner_dropdown_item)
                setAdapter(adapter)
            }
        } finally {
            attributes.recycle()
        }
    }
}
