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
package com.hippo.app

import android.annotation.SuppressLint
import android.content.Context
import android.content.DialogInterface
import android.view.LayoutInflater
import android.widget.CheckBox
import android.widget.EditText
import androidx.appcompat.app.AlertDialog
import com.google.android.material.textfield.TextInputLayout
import com.hippo.ehviewer.R

@SuppressLint("InflateParams")
class EditTextCheckBoxDialogBuilder(
    context: Context,
    text: String?,
    hint: String?,
    checkText: String?,
    checked: Boolean,
) : AlertDialog.Builder(context) {
    private val checkBox: CheckBox
    val isChecked: Boolean
        get() = checkBox.isChecked
    private val textInputLayout: TextInputLayout
    private val editText: EditText
    private var dialog: AlertDialog? = null
    val text: String
        get() = editText.text.toString()

    fun setError(error: CharSequence?) {
        textInputLayout.error = error
    }

    override fun create(): AlertDialog = super.create().also { dialog = it }

    init {
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_edittextcheckbox_builder, null)
        setView(view)
        checkBox = view.findViewById<CheckBox>(R.id.checkbox).apply {
            this.text = checkText
            isChecked = checked
        }
        view.setOnClickListener { checkBox.toggle() }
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
        textInputLayout = view.findViewById<TextInputLayout>(R.id.text_input_layout).apply {
            this.hint = hint
        }
    }
}
