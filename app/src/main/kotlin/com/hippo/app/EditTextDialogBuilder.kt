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
import android.content.DialogInterface
import android.view.LayoutInflater
import android.widget.EditText
import androidx.appcompat.app.AlertDialog
import com.google.android.material.textfield.TextInputLayout
import com.hippo.ehviewer.R

@SuppressLint("InflateParams")
class EditTextDialogBuilder(
    context: Context,
    text: String?,
    hint: String?,
) : AlertDialog.Builder(context) {
    private val textInputLayout: TextInputLayout
    val editText: EditText
    private var dialog: AlertDialog? = null
    val text: String
        get() = editText.text.toString()

    fun setError(error: CharSequence?) {
        textInputLayout.error = error
    }

    override fun create(): AlertDialog = super.create().also { dialog = it }

    init {
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_edittext_builder, null)
        setView(view)
        textInputLayout = (view as TextInputLayout).apply {
            this.hint = hint
        }
        editText = view.findViewById<EditText>(R.id.edit_text).apply {
            setText(text)
            setSelection(this.text.length)
            setOnEditorActionListener { _, _, _ ->
                dialog?.let {
                    it.getButton(DialogInterface.BUTTON_POSITIVE)?.performClick()
                    true
                } ?: false
            }
        }
    }
}
