/*
 * Copyright 2027 Moedog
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
package com.hippo.ehviewer.ui.dialog

import android.Manifest
import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.os.Environment
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.IdRes
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import androidx.core.net.toUri
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.hippo.ehviewer.R
import com.hippo.ehviewer.client.EhClient
import com.hippo.ehviewer.client.EhRequest
import com.hippo.ehviewer.client.EhUtils
import com.hippo.ehviewer.client.data.GalleryDetail
import com.hippo.ehviewer.client.data.GalleryInfo
import com.hippo.ehviewer.client.exception.EhException
import com.hippo.ehviewer.client.parser.ArchiveParser
import com.hippo.ehviewer.ui.MainActivity
import com.hippo.ehviewer.ui.scene.BaseScene.Companion.LENGTH_LONG
import com.hippo.ehviewer.ui.scene.BaseScene.Companion.LENGTH_SHORT
import com.hippo.ehviewer.ui.scene.EhCallback
import com.hippo.util.ExceptionUtils
import com.hippo.util.addTextToClipboard
import com.hippo.util.isAtLeastQ
import com.hippo.yorozuya.FileUtils
import java.text.NumberFormat
import rikka.core.res.resolveColor

internal class ArchiveListDialog(
    private val host: Fragment,
    private val currentGallery: () -> GalleryDetail?,
) {
    private var cachedArchives: Pair<ArchiveKey, ArchiveParser.Result>? = null
    private val storagePermission = host.registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) show(Mode.DIRECT)
    }

    fun show(mode: Mode) {
        val activity = host.activity as? MainActivity ?: return
        val viewOwner = host.viewLifecycleOwnerLiveData.value ?: return
        val detail = currentGallery() ?: return
        if (mode == Mode.DIRECT && !isAtLeastQ &&
            ContextCompat.checkSelfPermission(activity, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            return
        }
        if (detail.apiUid < 0) {
            activity.showTip(R.string.error_please_login_first, LENGTH_LONG)
            return
        }

        val key = ArchiveKey(detail.gid, detail.token, detail.archiveUrl, detail.apiUid, EhUtils.isExHentai)
        ArchiveDialogWindow(
            activity,
            viewOwner,
            mode,
            partialGp = key.isExHentai,
            onLoaded = { cachedArchives = key to it },
            onCancelDownload = {
                cachedArchives = null
                EhRequest()
                    .setMethod(EhClient.METHOD_CANCEL_ARCHIVE)
                    .setArgs(key.gid, key.token)
            },
            onSelected = { archive ->
                val token = detail.token
                if (token != null) {
                    if (!archive.isHAtH) cachedArchives = null
                    EhRequest()
                        .setMethod(EhClient.METHOD_DOWNLOAD_ARCHIVE)
                        .setArgs(detail.gid, token, archive.res, archive.isHAtH)
                        .setCallback(
                            DownloadArchiveListener(activity, detail) {
                                if (!archive.isHAtH) cachedArchives = null
                            },
                        )
                        .enqueue(viewOwner.lifecycleScope)
                }
            },
        ).show(key.url, key.gid, key.token, cachedArchives?.takeIf { it.first == key }?.second)
    }

    enum class Mode {
        DIRECT,
        HATH,
    }

    private data class ArchiveKey(val gid: Long, val token: String?, val url: String?, val apiUid: Long, val isExHentai: Boolean)

    private class DownloadArchiveListener(
        context: Context,
        private val info: GalleryInfo,
        private val onStarted: () -> Unit,
    ) : EhCallback<Nothing?, String?>(context) {
        override fun onSuccess(result: String?) {
            onStarted()
            result?.let {
                val uri = it.toUri()
                val intent = Intent().apply {
                    action = Intent.ACTION_VIEW
                    setDataAndType(uri, "application/zip")
                }
                val name = "${info.gid}-${EhUtils.getSuitableTitle(info)}.zip"
                try {
                    try {
                        application.topActivity?.let { activity ->
                            activity.startActivity(intent)
                            activity.addTextToClipboard(name, false)
                        }
                    } catch (_: ActivityNotFoundException) {
                        val r = DownloadManager.Request(uri).apply {
                            setDestinationInExternalPublicDir(
                                Environment.DIRECTORY_DOWNLOADS,
                                FileUtils.sanitizeFilename(name),
                            )
                            setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                        }
                        application.getSystemService<DownloadManager>()?.enqueue(r)
                    }
                } catch (e: Throwable) {
                    Log.e("ArchiveListDialog", "Archive download failed", e)
                    ExceptionUtils.throwIfFatal(e)
                }
            }
            showTip(R.string.download_archive_started, LENGTH_SHORT)
        }

        override fun onFailure(e: Exception) {
            if (e is EhException) {
                showTip(ExceptionUtils.getReadableString(e), LENGTH_LONG)
            } else {
                showTip(R.string.download_archive_failure, LENGTH_LONG)
                Log.e("ArchiveListDialog", "Archive download failed", e)
            }
        }

        override fun onCancel() {}
    }
}

private class ArchiveDialogWindow(
    private val activity: MainActivity,
    private val viewOwner: LifecycleOwner,
    private val mode: ArchiveListDialog.Mode,
    private val partialGp: Boolean,
    private val onLoaded: (ArchiveParser.Result) -> Unit,
    private val onCancelDownload: () -> EhRequest,
    private val onSelected: (ArchiveParser.Archive) -> Unit,
) : EhClient.Callback<ArchiveParser.Result>, DefaultLifecycleObserver {
    private val builder = AlertDialog.Builder(activity)
    private val inflater = LayoutInflater.from(builder.context)

    @SuppressLint("InflateParams")
    private val content = inflater.inflate(R.layout.dialog_archive_list, null)
    private val dialog = builder.setView(content).create()
    private var request: EhRequest? = null

    fun show(url: String?, gid: Long, token: String?, cachedResult: ArchiveParser.Result?) {
        dialog.setOnDismissListener {
            viewOwner.lifecycle.removeObserver(this)
            request?.cancel()
            request = null
        }
        dialog.show()
        viewOwner.lifecycle.addObserver(this)
        when {
            cachedResult != null -> bind(cachedResult)
            url == null -> showMessage(content.context.getString(R.string.no_archives))
            else -> {
                val request = EhRequest()
                    .setMethod(EhClient.METHOD_ARCHIVE_LIST)
                    .setArgs(url, gid, token)
                    .setCallback(this)
                this.request = request
                request.enqueue(viewOwner.lifecycleScope)
            }
        }
    }

    override fun onDestroy(owner: LifecycleOwner) {
        dialog.dismiss()
    }

    override fun onSuccess(result: ArchiveParser.Result) {
        if (request == null || !dialog.isShowing) return
        request = null
        onLoaded(result)
        bind(result)
    }

    override fun onFailure(e: Exception) {
        val method = request?.method ?: return
        request = null
        if (!dialog.isShowing) return

        val message = ExceptionUtils.getReadableString(e)
        if (method == EhClient.METHOD_CANCEL_ARCHIVE) {
            content.findViewById<View>(R.id.archive_cancel_download).isEnabled = true
            activity.showTip(message, LENGTH_LONG, useToast = true)
        } else {
            showMessage(message)
        }
    }

    override fun onCancel() {
        request = null
    }

    private fun showMessage(message: CharSequence) {
        content.findViewById<View>(R.id.progress).isVisible = false
        content.findViewById<TextView>(R.id.text).apply {
            text = message
            isVisible = true
        }
    }

    private fun bind(result: ArchiveParser.Result) {
        val context = content.context
        val unlockedArchive = result.unlockedArchive.takeIf { mode == ArchiveListDialog.Mode.DIRECT }
        val hasOptions = result.archiveList.isNotEmpty() || unlockedArchive != null
        content.findViewById<View>(R.id.progress).isVisible = false
        content.findViewById<View>(R.id.text).isVisible = false
        content.findViewById<View>(R.id.archive_options).isVisible = hasOptions
        if (!hasOptions) {
            showMessage(context.getString(R.string.no_archives))
            return
        }
        content.findViewById<View>(R.id.archive_funds).isVisible = result.funds != null
        result.funds?.let { funds ->
            val format = NumberFormat.getIntegerInstance(context.resources.configuration.locales[0])
            val gp = format.format(funds.fundsGP) + if (partialGp) "+" else ""
            bindBalance(R.id.archive_gp, R.id.archive_gp_badge, R.string.archive_balance_gp, gp)
            bindBalance(R.id.archive_credits, R.id.archive_credits_badge, R.string.archive_balance_credits, format.format(funds.fundsC))
        }

        bindCancelDownload(unlockedArchive)
        val downloadOptions = content.findViewById<LinearLayout>(R.id.archive_download_options)
        downloadOptions.removeAllViews()
        if (result.archiveList.isEmpty()) return

        val original = context.getString(R.string.archive_original)
        val options = when (mode) {
            ArchiveListDialog.Mode.DIRECT -> {
                val direct = result.archiveList.filterNot { it.isHAtH }
                listOf(
                    Option(original, direct.firstOrNull { it.res == "org" }),
                    Option(context.getString(R.string.archive_resample), direct.firstOrNull { it.res == "res" }),
                ) + direct.filter { it.res != "org" && it.res != "res" }.map { Option(it.name, it) }
            }
            ArchiveListDialog.Mode.HATH -> {
                val hath = result.archiveList.filter { it.isHAtH }
                val hathByResolution = hath.mapNotNull { archive -> archive.res.toIntOrNull()?.let { it to archive } }.toMap()
                listOf(Option(original, hath.firstOrNull { it.res == "org" })) +
                    (HATH_RESOLUTIONS + hathByResolution.keys).sorted().map { resolution ->
                        Option(context.getString(R.string.archive_resolution, resolution), hathByResolution[resolution])
                    }
            }
        }
        bindOptions(downloadOptions, options)
    }

    private fun bindCancelDownload(unlockedArchive: ArchiveParser.UnlockedArchive?) {
        val link = content.findViewById<TextView>(R.id.archive_cancel_download)
        link.isVisible = unlockedArchive != null
        if (unlockedArchive == null) return
        val type = when (unlockedArchive.type) {
            ArchiveParser.ArchiveType.ORIGINAL -> R.string.archive_original
            ArchiveParser.ArchiveType.RESAMPLE -> R.string.archive_resample
        }
        link.text = link.context.getString(R.string.archive_cancel_download, link.context.getString(type), unlockedArchive.unlockedAt)
        link.paintFlags = link.paintFlags or Paint.UNDERLINE_TEXT_FLAG
        link.isEnabled = true
        link.setOnClickListener {
            if (request != null) return@setOnClickListener
            link.isEnabled = false
            val cancellation = onCancelDownload().setCallback(this)
            request = cancellation
            cancellation.enqueue(viewOwner.lifecycleScope)
        }
    }

    private fun bindBalance(@IdRes amountId: Int, @IdRes badgeId: Int, @StringRes description: Int, amount: String) {
        val context = content.context
        content.findViewById<TextView>(amountId).apply {
            text = amount
            contentDescription = context.getString(description, amount)
        }
        content.findViewById<TextView>(badgeId).background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(context.theme.resolveColor(R.attr.tagBackgroundColor))
        }
    }

    private fun bindOptions(parent: LinearLayout, options: List<Option>) {
        val context = parent.context
        options.chunked(2).forEach { optionsInRow ->
            val row = LinearLayout(parent.context).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
            parent.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            // A lone option stays centered and takes the same width as the buttons in paired rows.
            row.weightSum = 2f
            optionsInRow.forEach { (label, archive) ->
                val item = inflater.inflate(R.layout.item_archive_option, row, false)
                val params = (item.layoutParams as LinearLayout.LayoutParams).apply {
                    width = 0
                    weight = 1f
                }
                row.addView(item, params)
                val summary = if (archive == null) {
                    context.getString(R.string.archive_unavailable)
                } else {
                    val cost = if (archive.cost == "Free" || archive.cost == "Free!") {
                        context.getString(R.string.archive_free)
                    } else {
                        archive.cost
                    }
                    context.getString(R.string.archive_option_summary, archive.size, cost)
                }
                item.findViewById<TextView>(R.id.archive_option_summary).text = summary
                item.findViewById<MaterialButton>(R.id.archive_option_button).apply {
                    text = label
                    contentDescription = context.getString(R.string.archive_option_description, label, summary)
                    isEnabled = archive != null
                    if (archive != null) {
                        setOnClickListener {
                            if (request != null) return@setOnClickListener
                            onSelected(archive)
                            dialog.dismiss()
                        }
                    }
                }
            }
        }
    }

    private data class Option(val label: String, val archive: ArchiveParser.Archive?)

    private companion object {
        val HATH_RESOLUTIONS = setOf(800, 1280, 1920, 2560)
    }
}
