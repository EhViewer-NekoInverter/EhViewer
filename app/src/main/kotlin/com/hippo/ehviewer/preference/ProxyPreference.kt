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
package com.hippo.ehviewer.preference

import android.annotation.SuppressLint
import android.content.Context
import android.content.DialogInterface
import android.util.AttributeSet
import android.view.View
import android.widget.EditText
import android.widget.Spinner
import androidx.appcompat.app.AlertDialog
import com.google.android.material.textfield.TextInputLayout
import com.hippo.ehviewer.EhApplication
import com.hippo.ehviewer.EhProxySelector
import com.hippo.ehviewer.R
import com.hippo.ehviewer.Settings
import com.hippo.network.InetValidator
import com.hippo.preference.DialogPreference
import com.hippo.yorozuya.MathUtils

class ProxyPreference(
    context: Context,
    attrs: AttributeSet? = null,
) : DialogPreference(context, attrs),
    View.OnClickListener {
    private var typeView: Spinner? = null
    private var ipInputLayout: TextInputLayout? = null
    private var ipView: EditText? = null
    private var portInputLayout: TextInputLayout? = null
    private var portView: EditText? = null
    private val proxyTypes: Array<String> = context.resources.getStringArray(R.array.proxy_types)

    init {
        dialogLayoutResource = R.layout.preference_dialog_proxy
        updateSummary(Settings.proxyType, Settings.proxyIp, Settings.proxyPort)
    }

    private fun getProxyTypeText(type: Int): String = proxyTypes[MathUtils.clamp(type, 0, proxyTypes.lastIndex)]

    private fun updateSummary(type: Int, ip: String?, port: Int) {
        var type1 = type
        if ((type1 == EhProxySelector.TYPE_HTTP || type1 == EhProxySelector.TYPE_SOCKS) &&
            (ip.isNullOrEmpty() || !InetValidator.isValidInetPort(port))
        ) {
            type1 = EhProxySelector.TYPE_SYSTEM
        }
        summary = if (type1 == EhProxySelector.TYPE_HTTP || type1 == EhProxySelector.TYPE_SOCKS) {
            val context = context
            context.getString(
                R.string.settings_advanced_proxy_summary_1,
                getProxyTypeText(type1),
                ip,
                port,
            )
        } else {
            val context = context
            context.getString(
                R.string.settings_advanced_proxy_summary_2,
                getProxyTypeText(type1),
            )
        }
    }

    override fun onPrepareDialogBuilder(builder: AlertDialog.Builder) {
        super.onPrepareDialogBuilder(builder)
        builder.setPositiveButton(android.R.string.ok, null)
    }

    @SuppressLint("SetTextI18n")
    override fun onDialogCreated(dialog: AlertDialog) {
        super.onDialogCreated(dialog)
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(this)
        typeView = dialog.findViewById(R.id.type)
        ipInputLayout = dialog.findViewById(R.id.ip_input_layout)
        ipView = dialog.findViewById(R.id.ip)
        portInputLayout = dialog.findViewById(R.id.port_input_layout)
        portView = dialog.findViewById(R.id.port)
        val type = Settings.proxyType
        typeView?.setSelection(
            MathUtils.clamp(
                type,
                0,
                proxyTypes.lastIndex,
            ),
        )
        ipView?.setText(Settings.proxyIp)
        val port = Settings.proxyPort
        val portString = if (!InetValidator.isValidInetPort(port)) {
            null
        } else {
            port.toString()
        }
        portView?.setText(portString)
    }

    override fun onDialogClosed(positiveResult: Boolean) {
        super.onDialogClosed(positiveResult)
        typeView = null
        ipInputLayout = null
        ipView = null
        portInputLayout = null
        portView = null
    }

    override fun onClick(v: View) {
        val typeView = typeView ?: return
        val ipInputLayout = ipInputLayout ?: return
        val ipView = ipView ?: return
        val portInputLayout = portInputLayout ?: return
        val portView = portView ?: return
        val currentDialog = dialog ?: return
        val type = typeView.selectedItemPosition
        val ip = ipView.text.toString().trim()
        if (ip.isEmpty()) {
            if (type == EhProxySelector.TYPE_HTTP || type == EhProxySelector.TYPE_SOCKS) {
                ipInputLayout.error = context.getString(R.string.text_is_empty)
                return
            }
        }
        ipInputLayout.error = null
        val port: Int
        val portString = portView.text.toString().trim()
        if (portString.isEmpty()) {
            if (type == EhProxySelector.TYPE_HTTP || type == EhProxySelector.TYPE_SOCKS) {
                portInputLayout.error = context.getString(R.string.text_is_empty)
                return
            } else {
                port = -1
            }
        } else {
            port = portString.toIntOrNull() ?: -1
            if (!InetValidator.isValidInetPort(port)) {
                portInputLayout.error = context.getString(R.string.proxy_invalid_port)
                return
            }
        }
        portInputLayout.error = null
        Settings.putProxyType(type)
        Settings.putProxyIp(ip)
        Settings.putProxyPort(port)
        updateSummary(type, ip, port)
        EhApplication.ehProxySelector.updateProxy()
        currentDialog.dismiss()
    }
}
