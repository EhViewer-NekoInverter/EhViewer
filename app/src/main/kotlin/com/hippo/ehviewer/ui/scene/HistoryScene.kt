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
import android.content.DialogInterface
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.core.view.GravityCompat
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingDataAdapter
import androidx.paging.cachedIn
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.StaggeredGridLayoutManager
import com.hippo.easyrecyclerview.EasyRecyclerView
import com.hippo.easyrecyclerview.FastScroller
import com.hippo.easyrecyclerview.HandlerDrawable
import com.hippo.ehviewer.EhApplication
import com.hippo.ehviewer.EhDB
import com.hippo.ehviewer.FavouriteStatusRouter
import com.hippo.ehviewer.R
import com.hippo.ehviewer.Settings
import com.hippo.ehviewer.client.EhUtils
import com.hippo.ehviewer.client.data.GalleryInfo
import com.hippo.ehviewer.client.getThumbKey
import com.hippo.ehviewer.client.thumbUrl
import com.hippo.ehviewer.dao.DownloadInfo
import com.hippo.ehviewer.dao.HistoryInfo
import com.hippo.ehviewer.download.DownloadManager
import com.hippo.ehviewer.download.DownloadManager.DownloadInfoListener
import com.hippo.ehviewer.ui.GalleryActivity
import com.hippo.ehviewer.ui.dialog.CommonOperations
import com.hippo.ehviewer.ui.dialog.SelectItemWithIconAdapter
import com.hippo.ehviewer.widget.SimpleRatingView
import com.hippo.scene.Announcer
import com.hippo.util.launchIO
import com.hippo.util.withUIContext
import com.hippo.view.ViewTransition
import com.hippo.widget.LoadImageView
import com.hippo.widget.recyclerview.AutoStaggeredGridLayoutManager
import com.hippo.yorozuya.ViewUtils
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import rikka.core.res.resolveColor

@SuppressLint("NotifyDataSetChanged")
class HistoryScene : ToolbarScene() {
    private var recyclerView: EasyRecyclerView? = null
    private val adapter: HistoryAdapter by lazy {
        HistoryAdapter(object : DiffUtil.ItemCallback<HistoryInfo>() {
            override fun areItemsTheSame(oldItem: HistoryInfo, newItem: HistoryInfo): Boolean = oldItem.gid == newItem.gid

            override fun areContentsTheSame(oldItem: HistoryInfo, newItem: HistoryInfo): Boolean = oldItem.gid == newItem.gid
        })
    }
    private val downloadInfoListener = object : DownloadInfoListener {
        override fun onAdd(info: DownloadInfo, list: List<DownloadInfo>, position: Int) {
            adapter.notifyDataSetChanged()
        }

        override fun onUpdate(info: DownloadInfo, list: List<DownloadInfo>) {}
        override fun onUpdateAll() {}
        override fun onReload() {
            adapter.notifyDataSetChanged()
        }

        override fun onChange() {
            adapter.notifyDataSetChanged()
        }

        override fun onRenameLabel(from: String, to: String) {}
        override fun onRemove(info: DownloadInfo, list: List<DownloadInfo>, position: Int) {
            adapter.notifyDataSetChanged()
        }

        override fun onUpdateLabels() {}
    }
    private val favouriteStatusRouterListener = FavouriteStatusRouter.Listener { _, _ ->
        adapter.notifyDataSetChanged()
    }

    override fun onDestroy() {
        super.onDestroy()
        DownloadManager.removeDownloadInfoListener(downloadInfoListener)
        EhApplication.favouriteStatusRouter.removeListener(favouriteStatusRouterListener)
    }

    override fun getNavCheckedItem(): Int = R.id.nav_history

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DownloadManager.addDownloadInfoListener(downloadInfoListener)
        EhApplication.favouriteStatusRouter.addListener(favouriteStatusRouterListener)
    }

    override fun onCreateViewWithToolbar(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val view = inflater.inflate(R.layout.scene_history, container, false)
        val content = view.findViewById<View>(R.id.content)
        val rv = content.findViewById<EasyRecyclerView>(R.id.recycler_view)
        val fastScroller = content.findViewById<FastScroller>(R.id.fast_scroller)
        val tip = view.findViewById<TextView>(R.id.tip)
        val viewTransition = ViewTransition(content, tip)
        ContextCompat.getDrawable(requireContext(), R.drawable.big_history)?.let { drawable ->
            drawable.setBounds(0, 0, drawable.intrinsicWidth, drawable.intrinsicHeight)
            tip.setCompoundDrawables(null, drawable, null, null)
        }
        val historyData = Pager(PagingConfig(20)) {
            EhDB.historyLazyList
        }.flow.cachedIn(viewLifecycleOwner.lifecycleScope)
        rv.apply {
            adapter = this@HistoryScene.adapter
            layoutManager = AutoStaggeredGridLayoutManager(0, StaggeredGridLayoutManager.VERTICAL).apply {
                columnSize = Settings.detailSize
                strategy = AutoStaggeredGridLayoutManager.Strategy.MIN_SIZE
            }
            clipToPadding = false
            clipChildren = false
        }
        ItemTouchHelper(HistoryItemTouchHelperCallback()).attachToRecyclerView(rv)
        fastScroller.attachToRecyclerView(rv)
        fastScroller.setHandlerDrawable(
            HandlerDrawable().apply { setColor(theme.resolveColor(R.attr.widgetColorThemeAccent)) },
        )
        recyclerView = rv
        viewLifecycleOwner.lifecycleScope.launch {
            historyData.collectLatest(adapter::submitData)
        }
        viewLifecycleOwner.lifecycleScope.launch {
            adapter.onPagesUpdatedFlow.collectLatest {
                viewTransition.showView(if (adapter.itemCount == 0) 1 else 0, true)
            }
        }
        return view
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setTitle(R.string.history)
        setNavigationIcon(R.drawable.ic_baseline_menu_24)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        recyclerView?.stopScroll()
        recyclerView = null
    }

    @SuppressLint("RtlHardcoded")
    override fun onNavigationClick() {
        toggleDrawer(GravityCompat.START)
    }

    override fun getMenuResId(): Int = R.menu.scene_history

    private fun showClearAllDialog() {
        AlertDialog.Builder(requireContext())
            .setMessage(R.string.clear_all_history)
            .setPositiveButton(R.string.clear_all) { _, which ->
                if (which != DialogInterface.BUTTON_POSITIVE) return@setPositiveButton
                lifecycleScope.launchIO {
                    EhDB.clearHistoryInfo()
                    withUIContext { adapter.refresh() }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    override fun onMenuItemClick(item: MenuItem): Boolean {
        if (item.itemId == R.id.action_clear_all) {
            showClearAllDialog()
            return true
        }
        return false
    }

    fun onItemClick(view: View, gi: GalleryInfo): Boolean {
        val args = Bundle().apply {
            putString(GalleryDetailScene.KEY_ACTION, GalleryDetailScene.ACTION_GALLERY_INFO)
            putParcelable(GalleryDetailScene.KEY_GALLERY_INFO, gi)
        }
        val announcer = Announcer(GalleryDetailScene::class.java, args).apply {
            tranHelper = view.findViewById<View>(R.id.thumb)?.let(::EnterGalleryDetailTransaction)
        }
        startScene(announcer)
        return true
    }

    fun onItemLongClick(gi: GalleryInfo): Boolean {
        val context = requireContext()
        val activity = mainActivity ?: return false
        val downloaded = DownloadManager.getDownloadState(gi.gid) != DownloadInfo.STATE_INVALID
        val favourited = gi.favoriteSlot != -2
        val items = buildList<CharSequence> {
            add(context.getString(R.string.read))
            add(context.getString(if (downloaded) R.string.delete_downloads else R.string.download))
            add(context.getString(if (favourited) R.string.remove_from_favourites else R.string.add_to_favourites))
            add(context.getString(R.string.delete))
            if (downloaded) add(context.getString(R.string.download_move_dialog_title))
        }.toTypedArray()
        val icons = buildList {
            add(R.drawable.v_book_open_x24)
            add(if (downloaded) R.drawable.v_delete_x24 else R.drawable.v_download_x24)
            add(if (favourited) R.drawable.v_heart_broken_x24 else R.drawable.v_heart_x24)
            add(R.drawable.v_delete_x24)
            if (downloaded) add(R.drawable.v_folder_move_x24)
        }.toIntArray()
        AlertDialog.Builder(context)
            .setTitle(EhUtils.getSuitableTitle(gi))
            .setAdapter(SelectItemWithIconAdapter(context, items, icons)) { _, which ->
                when (which) {
                    0 -> {
                        lifecycleScope.launchIO { EhDB.putHistoryInfo(gi) }
                        val intent = Intent(activity, GalleryActivity::class.java).apply {
                            action = GalleryActivity.ACTION_EH
                            putExtra(GalleryActivity.KEY_GALLERY_INFO, gi)
                        }
                        startActivity(intent)
                    }
                    1 -> if (downloaded) {
                        AlertDialog.Builder(context)
                            .setTitle(R.string.download_remove_dialog_title)
                            .setMessage(getString(R.string.download_remove_dialog_message, gi.title))
                            .setPositiveButton(android.R.string.ok) { _, _ ->
                                DownloadManager.deleteDownload(gi.gid)
                            }
                            .show()
                    } else {
                        CommonOperations.startDownload(activity, gi, false)
                    }
                    2 -> if (favourited) {
                        CommonOperations.removeFromFavorites(activity, gi, RemoveFromFavoriteListener(context))
                    } else {
                        CommonOperations.addToFavorites(activity, gi, AddToFavoriteListener(context), false)
                    }
                    3 -> lifecycleScope.launchIO {
                        (gi as? HistoryInfo)?.let { EhDB.deleteHistoryInfo(it) }
                        withUIContext { adapter.refresh() }
                    }
                    4 -> {
                        val labels = buildList {
                            add(getString(R.string.default_download_label_name))
                            addAll(DownloadManager.labelList.mapNotNull { it.label })
                        }.toTypedArray()
                        AlertDialog.Builder(context)
                            .setTitle(R.string.download_move_dialog_title)
                            .setItems(labels) { _, selected ->
                                val downloadInfo = DownloadManager.getDownloadInfo(gi.gid) ?: return@setItems
                                val label = if (selected == 0) null else labels[selected]
                                DownloadManager.changeLabel(listOf(downloadInfo), label)
                            }
                            .show()
                    }
                }
            }.show()
        return true
    }

    private class AddToFavoriteListener(context: Context) : EhCallback<GalleryListScene?, Unit>(context) {
        override fun onSuccess(result: Unit) {
            showTip(R.string.add_to_favorite_success, LENGTH_SHORT)
        }

        override fun onFailure(e: Exception) {
            showTip(R.string.add_to_favorite_failure, LENGTH_LONG)
        }

        override fun onCancel() {}
    }

    private class RemoveFromFavoriteListener(context: Context) : EhCallback<GalleryListScene?, Unit>(context) {
        override fun onSuccess(result: Unit) {
            showTip(R.string.remove_from_favorite_success, LENGTH_SHORT)
        }

        override fun onFailure(e: Exception) {
            showTip(R.string.remove_from_favorite_failure, LENGTH_LONG)
        }

        override fun onCancel() {}
    }

    private class HistoryHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val card: View = itemView.findViewById(R.id.card)
        val thumb: LoadImageView = itemView.findViewById(R.id.thumb)
        val title: TextView = itemView.findViewById(R.id.title)
        val uploader: TextView = itemView.findViewById(R.id.uploader)
        val rating: SimpleRatingView = itemView.findViewById(R.id.rating)
        val category: TextView = itemView.findViewById(R.id.category)
        val posted: TextView = itemView.findViewById(R.id.posted)
        val simpleLanguage: TextView = itemView.findViewById(R.id.simple_language)
        val pages: TextView = itemView.findViewById(R.id.pages)
        val downloaded: ImageView = itemView.findViewById(R.id.downloaded)
        val favourited: ImageView = itemView.findViewById(R.id.favourited)
    }

    private inner class HistoryAdapter(diffCallback: DiffUtil.ItemCallback<HistoryInfo>) : PagingDataAdapter<HistoryInfo, HistoryHolder>(diffCallback) {
        private val listThumbWidth: Int
        private val listThumbHeight: Int

        init {
            @SuppressLint("InflateParams")
            val calculator = layoutInflater.inflate(R.layout.item_gallery_list_thumb_height, null)
            ViewUtils.measureView(calculator, 1024, ViewGroup.LayoutParams.WRAP_CONTENT)
            listThumbHeight = calculator.measuredHeight
            listThumbWidth = listThumbHeight * 2 / 3
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): HistoryHolder {
            val holder = HistoryHolder(layoutInflater.inflate(R.layout.item_history, parent, false))
            holder.thumb.layoutParams = holder.thumb.layoutParams.apply {
                width = listThumbWidth
                height = listThumbHeight
            }
            return holder
        }

        override fun onBindViewHolder(holder: HistoryHolder, position: Int) {
            val gi: GalleryInfo = getItem(position) ?: return
            gi.thumbUrl?.let { holder.thumb.load(getThumbKey(gi.gid), it, hardware = false) }
            holder.title.text = EhUtils.getSuitableTitle(gi)
            holder.uploader.text = gi.uploader
            holder.rating.rating = gi.rating
            val category = holder.category
            val newCategoryText = EhUtils.getCategory(gi.category)
            if (!newCategoryText.contentEquals(category.text)) {
                category.text = newCategoryText
                category.setBackgroundColor(EhUtils.getCategoryColor(gi.category))
            }
            holder.posted.text = gi.posted
            holder.pages.text = null
            holder.pages.isVisible = false
            holder.simpleLanguage.text = gi.simpleLanguage?.takeIf { it.isNotEmpty() }
            holder.simpleLanguage.isVisible = !gi.simpleLanguage.isNullOrEmpty()
            holder.downloaded.isVisible = DownloadManager.containDownloadInfo(gi.gid)
            holder.favourited.isVisible = gi.favoriteSlot != -2
            // Update transition name
            ViewCompat.setTransitionName(
                holder.thumb,
                TransitionNameFactory.getThumbTransitionName(gi.gid),
            )
            holder.card.setOnClickListener { onItemClick(holder.itemView, gi) }
            holder.card.setOnLongClickListener { onItemLongClick(gi) }
        }
    }

    private inner class HistoryItemTouchHelperCallback : ItemTouchHelper.Callback() {
        override fun getMovementFlags(
            recyclerView: RecyclerView,
            viewHolder: RecyclerView.ViewHolder,
        ): Int = makeMovementFlags(0, ItemTouchHelper.LEFT)

        override fun getSwipeThreshold(viewHolder: RecyclerView.ViewHolder): Float = 0.3f

        override fun onMove(
            recyclerView: RecyclerView,
            viewHolder: RecyclerView.ViewHolder,
            target: RecyclerView.ViewHolder,
        ): Boolean = false

        override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
            val position = viewHolder.bindingAdapterPosition
            lifecycleScope.launchIO {
                adapter.peek(position)?.let { EhDB.deleteHistoryInfo(it) }
                withUIContext { adapter.refresh() }
            }
        }
    }
}
