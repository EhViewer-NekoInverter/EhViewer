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
package com.hippo.app

import android.annotation.SuppressLint
import android.content.Context
import android.view.LayoutInflater
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.ListView
import androidx.appcompat.app.AlertDialog
import com.hippo.ehviewer.R

@SuppressLint("InflateParams")
class ListCheckBoxDialogBuilder(
    context: Context,
    items: List<CharSequence>,
    listener: (ListCheckBoxDialogBuilder, AlertDialog?, Int) -> Unit,
    checkText: String?,
    checked: Boolean,
) : AlertDialog.Builder(context) {
    private val checkBox: CheckBox
    private var dialog: AlertDialog? = null
    val isChecked: Boolean
        get() = checkBox.isChecked

    override fun create(): AlertDialog = super.create().also { dialog = it }

    init {
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_list_checkbox_builder, null)
        setView(view)
        view.findViewById<ListView>(R.id.list_view).apply {
            adapter = ArrayAdapter(context, R.layout.item_select_dialog, items)
            setOnItemClickListener { _, _, position, _ ->
                listener(this@ListCheckBoxDialogBuilder, dialog, position)
                dialog?.dismiss()
            }
        }
        checkBox = view.findViewById<CheckBox>(R.id.checkbox).apply {
            text = checkText
            isChecked = checked
        }
    }
}
