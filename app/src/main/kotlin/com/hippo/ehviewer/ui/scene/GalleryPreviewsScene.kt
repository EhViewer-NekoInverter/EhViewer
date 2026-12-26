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
package com.hippo.ehviewer.ui.scene

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.recyclerview.widget.RecyclerView
import com.hippo.easyrecyclerview.EasyRecyclerView
import com.hippo.easyrecyclerview.MarginItemDecoration
import com.hippo.ehviewer.R
import com.hippo.ehviewer.Settings
import com.hippo.ehviewer.client.EhClient
import com.hippo.ehviewer.client.EhRequest
import com.hippo.ehviewer.client.EhUrl
import com.hippo.ehviewer.client.data.GalleryDetail
import com.hippo.ehviewer.client.data.GalleryInfo
import com.hippo.ehviewer.client.data.GalleryPreview
import com.hippo.ehviewer.client.data.PreviewSet
import com.hippo.ehviewer.client.exception.EhException
import com.hippo.ehviewer.ui.GalleryActivity
import com.hippo.util.getParcelableCompat
import com.hippo.widget.ContentLayout
import com.hippo.widget.ContentLayout.ContentHelper
import com.hippo.widget.LoadImageView
import com.hippo.widget.Slider
import com.hippo.widget.recyclerview.AutoGridLayoutManager
import com.hippo.yorozuya.LayoutUtils

class GalleryPreviewsScene : ToolbarScene() {
    private var galleryInfo: GalleryInfo? = null
    private var recyclerView: EasyRecyclerView? = null
    private var adapter: GalleryPreviewAdapter? = null
    private var helper: GalleryPreviewHelper? = null
    private var hasFirstRefresh = false
    private var scrollTo = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            onInit()
        } else {
            onRestore(savedInstanceState)
        }
    }

    private fun onInit() {
        val args = arguments ?: return
        galleryInfo = args.getParcelableCompat(KEY_GALLERY_INFO)
        scrollTo = args.getInt(KEY_SCROLL_TO)
    }

    private fun onRestore(savedInstanceState: Bundle) {
        galleryInfo = savedInstanceState.getParcelableCompat(KEY_GALLERY_INFO)
        hasFirstRefresh = savedInstanceState.getBoolean(KEY_HAS_FIRST_REFRESH)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        val shouldRefreshAgain = helper?.shownViewIndex == 1
        outState.putBoolean(KEY_HAS_FIRST_REFRESH, if (shouldRefreshAgain) false else hasFirstRefresh)
        outState.putParcelable(KEY_GALLERY_INFO, galleryInfo)
    }

    override fun onCreateViewWithToolbar(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val contentLayout = inflater.inflate(
            R.layout.scene_gallery_previews,
            container,
            false,
        ) as ContentLayout
        contentLayout.hideFastScroll()
        val adapter = GalleryPreviewAdapter().also { this.adapter = it }
        val context = requireContext()
        val padding = LayoutUtils.dpToPx(context, 4f)
        recyclerView = contentLayout.recyclerView.apply {
            this.adapter = adapter
            layoutManager = AutoGridLayoutManager(
                context,
                Settings.previewSize,
                LayoutUtils.dpToPx(context, 16f),
            ).apply {
                setStrategy(AutoGridLayoutManager.STRATEGY_SUITABLE_SIZE)
            }
            clipToPadding = false
            addItemDecoration(MarginItemDecoration(padding, padding, padding, padding, padding))
        }
        val helper = GalleryPreviewHelper().also { this.helper = it }
        contentLayout.setHelper(helper)

        // Only refresh for the first time
        if (!hasFirstRefresh) {
            hasFirstRefresh = true
            if (scrollTo == -1) {
                helper.goTo(1)
                scrollTo = 0
            } else {
                helper.firstRefresh()
            }
        }
        return contentLayout
    }

    override fun onDestroyView() {
        super.onDestroyView()
        if (helper?.shownViewIndex == 1) {
            hasFirstRefresh = false
        }
        recyclerView?.stopScroll()
        recyclerView = null
        adapter = null
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setTitle(R.string.gallery_previews)
        setNavigationIcon(R.drawable.v_arrow_left_dark_x24)
    }

    override fun getMenuResId(): Int = if ((galleryInfo as? GalleryDetail)?.previewPages?.let { it > 1 } == true) R.menu.scene_gallery_previews else 0

    override fun onMenuItemClick(item: MenuItem): Boolean {
        val context = context ?: return false
        if (item.itemId != R.id.action_go_to) return false
        val helper = helper ?: return true
        val pages = helper.pages
        if (pages > 1 && helper.canGoTo()) {
            showGoToDialog(context, pages, helper.pageForTop)
        }
        return true
    }

    private fun showGoToDialog(context: Context, pages: Int, currentPage: Int) {
        val dialog = AlertDialog.Builder(context)
            .setTitle(R.string.go_to)
            .setView(R.layout.dialog_go_to)
            .setPositiveButton(android.R.string.ok, null)
            .show()
        dialog.findViewById<TextView>(R.id.start)?.text = "1"
        dialog.findViewById<TextView>(R.id.end)?.text = pages.toString()
        val slider = dialog.findViewById<Slider>(R.id.slider)?.apply {
            setRange(1, pages)
            progress = currentPage + 1
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val page = (slider?.progress ?: return@setOnClickListener) - 1
            val currentHelper = helper
            if (page in 0 until pages && currentHelper != null) {
                currentHelper.goTo(page)
                dialog.dismiss()
            } else {
                showTip(R.string.error_out_of_range, LENGTH_LONG)
            }
        }
    }

    override fun onNavigationClick() {
        onBackPressed()
    }

    fun onItemClick(position: Int): Boolean {
        val context = context ?: return true
        val info = galleryInfo ?: return true
        val preview = helper?.dataAt(position) ?: return true
        val intent = Intent(context, GalleryActivity::class.java).apply {
            action = GalleryActivity.ACTION_EH
            putExtra(GalleryActivity.KEY_GALLERY_INFO, info)
            putExtra(GalleryActivity.KEY_PAGE, preview.position)
        }
        startActivity(intent)
        return true
    }

    private fun onGetPreviewSetSuccess(result: Pair<PreviewSet, Int>, taskId: Int) {
        val currentHelper = helper ?: return
        val info = galleryInfo ?: return
        if (!currentHelper.isCurrentTask(taskId)) return
        val previewSet = result.first
        val size = previewSet.size
        val list = List(size) { previewSet.galleryPreview(info.gid, it) }
        currentHelper.onGetPageData(taskId, result.second, 0, null, null, list)
        if (scrollTo != 0 && scrollTo < size) {
            currentHelper.scrollTo(scrollTo)
            scrollTo = 0
        }
    }

    private fun onGetPreviewSetFailure(e: Exception, taskId: Int) {
        helper?.takeIf { it.isCurrentTask(taskId) }?.onGetException(taskId, e)
    }

    private class GalleryPreviewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val image: LoadImageView = itemView.findViewById(R.id.image)
        val text: TextView = itemView.findViewById(R.id.text)
    }

    private inner class GetPreviewSetListener(
        context: Context,
        private val taskId: Int,
    ) : EhCallback<GalleryPreviewsScene, Pair<PreviewSet, Int>>(context) {
        override fun onSuccess(result: Pair<PreviewSet, Int>) {
            onGetPreviewSetSuccess(result, taskId)
        }

        override fun onFailure(e: Exception) {
            onGetPreviewSetFailure(e, taskId)
        }

        override fun onCancel() {}
    }

    private inner class GalleryPreviewAdapter : RecyclerView.Adapter<GalleryPreviewHolder>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): GalleryPreviewHolder = GalleryPreviewHolder(
            layoutInflater.inflate(R.layout.item_gallery_preview, parent, false),
        )

        @SuppressLint("SetTextI18n")
        override fun onBindViewHolder(holder: GalleryPreviewHolder, position: Int) {
            helper?.dataAt(position)?.let {
                it.load(holder.image)
                holder.text.text = (it.position + 1).toString()
            }
            holder.itemView.setOnClickListener { onItemClick(holder.bindingAdapterPosition) }
        }

        override fun getItemCount(): Int = helper?.size ?: 0
    }

    private inner class GalleryPreviewHelper : ContentHelper<GalleryPreview>() {
        override fun getPageData(
            taskId: Int,
            type: Int,
            page: Int,
            index: String?,
            isNext: Boolean,
        ) {
            val info = galleryInfo
            if (mainActivity == null || info == null) {
                onGetException(taskId, EhException(getString(R.string.error_cannot_find_gallery)))
                return
            }
            val url = EhUrl.getGalleryDetailUrl(info.gid, info.token, page, false)
            EhRequest().apply {
                setMethod(EhClient.METHOD_GET_PREVIEW_SET)
                setCallback(GetPreviewSetListener(context, taskId))
                setArgs(url)
            }.enqueue(this@GalleryPreviewsScene)
        }

        override val context
            get() = this@GalleryPreviewsScene.requireContext()

        @SuppressLint("NotifyDataSetChanged")
        override fun notifyDataSetChanged() {
            adapter?.notifyDataSetChanged()
        }

        override fun notifyItemRangeInserted(positionStart: Int, itemCount: Int) {
            adapter?.notifyItemRangeInserted(positionStart, itemCount)
        }

        override fun isDuplicate(d1: GalleryPreview, d2: GalleryPreview): Boolean = false
    }

    companion object {
        const val KEY_GALLERY_INFO = "gallery_info"
        const val KEY_SCROLL_TO = "scroll_to"
        private const val KEY_HAS_FIRST_REFRESH = "has_first_refresh"
    }
}
