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
import android.content.DialogInterface
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.PopupMenu
import androidx.appcompat.widget.Toolbar
import androidx.core.content.ContextCompat
import androidx.core.util.size
import androidx.core.view.GravityCompat
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.drawerlayout.widget.DrawerLayout
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.SimpleItemAnimator
import androidx.recyclerview.widget.StaggeredGridLayoutManager
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.hippo.app.CheckBoxDialogBuilder
import com.hippo.app.EditTextDialogBuilder
import com.hippo.easyrecyclerview.EasyRecyclerView
import com.hippo.easyrecyclerview.EasyRecyclerView.CustomChoiceListener
import com.hippo.easyrecyclerview.FastScroller
import com.hippo.easyrecyclerview.FastScroller.OnDragHandlerListener
import com.hippo.easyrecyclerview.HandlerDrawable
import com.hippo.easyrecyclerview.LinearDividerItemDecoration
import com.hippo.easyrecyclerview.MarginItemDecoration
import com.hippo.ehviewer.EhDB
import com.hippo.ehviewer.R
import com.hippo.ehviewer.Settings
import com.hippo.ehviewer.client.EhUtils
import com.hippo.ehviewer.client.getThumbKey
import com.hippo.ehviewer.dao.DownloadInfo
import com.hippo.ehviewer.download.DownloadManager
import com.hippo.ehviewer.download.DownloadManager.DownloadInfoListener
import com.hippo.ehviewer.download.DownloadService
import com.hippo.ehviewer.download.DownloadService.Companion.clear
import com.hippo.ehviewer.spider.DownloadInfoMagics.encodeMagicRequest
import com.hippo.ehviewer.spider.SpiderDen
import com.hippo.ehviewer.ui.GalleryActivity
import com.hippo.ehviewer.widget.SimpleRatingView
import com.hippo.scene.Announcer
import com.hippo.util.launchIO
import com.hippo.util.launchNonCancellable
import com.hippo.util.launchUI
import com.hippo.view.ViewTransition
import com.hippo.widget.FabLayout
import com.hippo.widget.FabLayout.OnClickFabListener
import com.hippo.widget.LoadImageView
import com.hippo.widget.recyclerview.AutoStaggeredGridLayoutManager
import com.hippo.yorozuya.FileUtils
import com.hippo.yorozuya.LayoutUtils
import com.hippo.yorozuya.ViewUtils
import com.hippo.yorozuya.collect.LongList
import kotlin.math.abs
import rikka.core.res.resolveColor

@SuppressLint("RtlHardcoded")
class DownloadsScene :
    ToolbarScene(),
    DownloadInfoListener,
    OnClickFabListener,
    OnDragHandlerListener {
    private val labels = mutableListOf<String>()
    private var label: String? = null
    private var list: MutableList<DownloadInfo>? = null
    private var tip: TextView? = null
    private var fastScroller: FastScroller? = null
    private var recyclerView: EasyRecyclerView? = null
    private var viewTransition: ViewTransition? = null
    private var fabLayout: FabLayout? = null
    private var adapter: DownloadAdapter? = null
    private var itemTouchHelper: ItemTouchHelper? = null
    private var layoutManager: AutoStaggeredGridLayoutManager? = null
    private var labelAdapter: DownloadLabelAdapter? = null
    private var labelItemTouchHelper: ItemTouchHelper? = null
    private var keyword: String? = null
    private var sort = Settings.defaultSortingMethod
    private var type = -1
    private var initPosition = -1

    override fun getNavCheckedItem(): Int = R.id.nav_downloads

    private fun initLabels() {
        labels.clear()
        labels.add(getString(R.string.download_all))
        labels.add(getString(R.string.default_download_label_name))
        labels.addAll(DownloadManager.labelList.mapNotNull { it.label })
    }

    private fun handleArguments(args: Bundle?): Boolean {
        args ?: return false
        if (ACTION_CLEAR_DOWNLOAD_SERVICE == args.getString(KEY_ACTION)) {
            clear()
        }
        val gid = args.getLong(KEY_GID, -1L)
        if (gid != -1L) {
            DownloadManager.getDownloadInfo(gid)?.let { info ->
                label = info.label
                updateForLabel()
                updateView()

                val position = list?.indexOf(info) ?: -1
                val rv = recyclerView
                if (position >= 0 && rv != null) {
                    rv.scrollToPosition(position)
                } else {
                    initPosition = position
                }
                return true
            }
        }
        return false
    }

    override fun onNewArguments(args: Bundle) {
        handleArguments(args)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DownloadManager.addDownloadInfoListener(this)
        if (savedInstanceState == null) {
            onInit()
        } else {
            onRestore(savedInstanceState)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        list = null
        DownloadManager.removeDownloadInfoListener(this)
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun updateForLabel() {
        val currentList = when (label) {
            null -> DownloadManager.allDownloadInfoList
            getString(R.string.default_download_label_name) -> DownloadManager.defaultDownloadInfoList
            else -> DownloadManager.getLabelDownloadInfoList(label) ?: run {
                label = null
                DownloadManager.allDownloadInfoList
            }
        }

        val currentKeyword = keyword
        val filtered = if (type != -1) {
            currentList.filterTo(mutableListOf()) { info ->
                (currentKeyword != null && EhUtils.getSuitableTitle(info).contains(currentKeyword, true)) ||
                    info.state == type
            }
        } else {
            currentList
        }

        if (sort == 10) {
            list = filtered.shuffled().toMutableList()
        } else {
            filtered.sortWith { o1, o2 ->
                val title1 = EhUtils.getSuitableTitle(o1)
                val title2 = EhUtils.getSuitableTitle(o2)
                when (sort) {
                    0 -> o2.time.compareTo(o1.time)
                    1 -> o1.time.compareTo(o2.time)
                    2 -> title1.compareTo(title2, true)
                    3 -> title2.compareTo(title1, true)
                    4 -> getAuthor(title1).compareTo(getAuthor(title2), true)
                    5 -> getAuthor(title2).compareTo(getAuthor(title1), true)
                    6 -> getName(title1).compareTo(getName(title2), true)
                    7 -> getName(title2).compareTo(getName(title1), true)
                    8 -> o1.category.compareTo(o2.category)
                    9 -> o2.category.compareTo(o1.category)
                    else -> 0
                }
            }
            list = filtered
        }

        adapter?.notifyDataSetChanged()
        updateTitle()
        Settings.putRecentDownloadLabel(label)
    }

    private fun updateTitle() {
        setTitle(
            getString(
                R.string.scene_download_title,
                label ?: getString(R.string.download_all),
            ),
        )
    }

    private fun onInit() {
        if (!handleArguments(arguments)) {
            label = Settings.recentDownloadLabel
            updateForLabel()
        }
    }

    private fun onRestore(savedInstanceState: Bundle) {
        label = savedInstanceState.getString(KEY_LABEL)
        updateForLabel()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_LABEL, label)
    }

    override fun onCreateViewWithToolbar(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val view = inflater.inflate(R.layout.scene_download, container, false)
        val content = view.findViewById<View>(R.id.content)
        val rv = content.findViewById<EasyRecyclerView>(R.id.recycler_view)
        val scroller = content.findViewById<FastScroller>(R.id.fast_scroller)
        val fab = view.findViewById<FabLayout>(R.id.fab_layout)
        val tipView = view.findViewById<TextView>(R.id.tip)

        recyclerView = rv
        fastScroller = scroller
        fabLayout = fab
        tip = tipView
        viewTransition = ViewTransition(content, tipView)

        val context = requireContext()
        val resources = context.resources
        ContextCompat.getDrawable(context, R.drawable.big_download)?.let { drawable ->
            drawable.setBounds(0, 0, drawable.intrinsicWidth, drawable.intrinsicHeight)
            tipView.setCompoundDrawables(null, drawable, null, null)
        }
        val downloadAdapter = DownloadAdapter().apply { setHasStableIds(true) }
        adapter = downloadAdapter
        val lm = AutoStaggeredGridLayoutManager(0, StaggeredGridLayoutManager.VERTICAL).apply {
            columnSize = Settings.detailSize
            strategy = AutoStaggeredGridLayoutManager.Strategy.MIN_SIZE
        }
        layoutManager = lm
        val interval = resources.getDimensionPixelOffset(R.dimen.gallery_list_interval)
        val paddingH = resources.getDimensionPixelOffset(R.dimen.gallery_list_margin_h)
        val paddingV = resources.getDimensionPixelOffset(R.dimen.gallery_list_margin_v)
        rv.apply {
            adapter = downloadAdapter
            layoutManager = lm
            clipToPadding = false
            clipChildren = false
            setChoiceMode(EasyRecyclerView.CHOICE_MODE_MULTIPLE_CUSTOM)
            setCustomCheckedListener(DownloadChoiceListener())
            (itemAnimator as? SimpleItemAnimator)?.supportsChangeAnimations = false
            addItemDecoration(MarginItemDecoration(interval, paddingH, paddingV, paddingH, paddingV))
            if (initPosition >= 0) {
                scrollToPosition(initPosition)
                initPosition = -1
            }
        }
        itemTouchHelper = ItemTouchHelper(DownloadItemTouchHelperCallback()).also {
            it.attachToRecyclerView(rv)
        }
        scroller.apply {
            attachToRecyclerView(rv)
            setHandlerDrawable(HandlerDrawable().apply { setColor(theme.resolveColor(R.attr.widgetColorThemeAccent)) })
            setOnDragHandlerListener(this@DownloadsScene)
        }
        fab.apply {
            setExpanded(expanded = false, animation = false)
            setHidePrimaryFab(true)
            setAutoCancel(false)
            setOnClickFabListener(this@DownloadsScene)
        }
        addAboveSnackView(fab)
        updateView()
        return view
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        updateTitle()
        setNavigationIcon(R.drawable.ic_baseline_menu_24)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        recyclerView?.stopScroll()
        recyclerView = null
        fabLayout?.let(::removeAboveSnackView)
        fabLayout = null
        viewTransition = null
        adapter = null
        layoutManager = null
    }

    override fun onNavigationClick() {
        toggleDrawer(GravityCompat.START)
    }

    override fun getMenuResId(): Int = R.menu.scene_download

    override fun onMenuItemClick(item: MenuItem): Boolean {
        val activity = mainActivity ?: return false
        val rv = recyclerView ?: return false
        return !rv.isInCustomChoice && when (item.itemId) {
            R.id.action_filter -> {
                AlertDialog.Builder(requireActivity())
                    .setSingleChoiceItems(R.array.download_state, type + 1) { dialog, which ->
                        dialog.dismiss()
                        if (which == 6) {
                            showFilterTitleDialog()
                        } else {
                            type = which - 1
                            keyword = null
                            updateForLabel()
                            updateView()
                        }
                    }
                    .show()
                true
            }
            R.id.action_start_all -> {
                val intent = Intent(activity, DownloadService::class.java).apply {
                    action = DownloadService.ACTION_START_ALL
                }
                ContextCompat.startForegroundService(activity, intent)
                true
            }
            R.id.action_stop_all -> {
                DownloadManager.stopAllDownload()
                true
            }
            R.id.action_open_download_labels -> {
                openDrawer(GravityCompat.END)
                true
            }
            R.id.action_reset_reading_progress -> {
                AlertDialog.Builder(requireContext())
                    .setMessage(R.string.reset_reading_progress_message)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(android.R.string.ok) { _, _ ->
                        lifecycleScope.launchNonCancellable {
                            DownloadManager.resetAllReadingProgress()
                        }
                    }.show()
                true
            }
            R.id.action_start_all_reversed -> {
                val currentList = list ?: return true
                val gidList = LongList(
                    currentList.asReversed()
                        .filter { it.state != DownloadInfo.STATE_FINISH }
                        .mapTo(mutableListOf()) { it.gid },
                )
                val intent = Intent(activity, DownloadService::class.java).apply {
                    action = DownloadService.ACTION_START_RANGE
                    putExtra(DownloadService.KEY_GID_LIST, gidList)
                }
                ContextCompat.startForegroundService(activity, intent)
                true
            }
            R.id.action_sort -> {
                AlertDialog.Builder(requireActivity())
                    .setSingleChoiceItems(R.array.download_sort, sort) { dialog, which ->
                        sort = which
                        Settings.putDefaultSortingMethod(which)
                        dialog.dismiss()
                        updateForLabel()
                        updateView()
                    }
                    .show()
                true
            }
            else -> false
        }
    }

    private fun showFilterTitleDialog() {
        val builder = EditTextDialogBuilder(
            requireActivity(),
            null,
            getString(R.string.download_filter_title),
        ).apply {
            setTitle(R.string.search)
            setPositiveButton(android.R.string.ok, null)
        }
        val dialog = builder.show()
        dialog.getButton(DialogInterface.BUTTON_POSITIVE)?.setOnClickListener {
            val text = builder.text.trim()
            if (text.isEmpty()) {
                builder.setError(getString(R.string.text_is_empty))
            } else {
                builder.setError(null)
                dialog.dismiss()
                type = 5
                keyword = text.lowercase()
                updateForLabel()
                updateView()
            }
        }
    }

    fun updateView() {
        viewTransition?.showView(if (list.isNullOrEmpty()) 1 else 0)
    }

    override fun onCreateDrawerView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val view = inflater.inflate(R.layout.drawer_list_rv, container, false)
        view.findViewById<Toolbar>(R.id.toolbar).apply {
            setTitle(R.string.download_labels)
            inflateMenu(R.menu.drawer_download)
            setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    R.id.action_add -> {
                        showNewLabelDialog()
                        true
                    }
                    R.id.action_default_download_label -> {
                        val items = buildList {
                            add(getString(R.string.let_me_select))
                            add(getString(R.string.default_download_label_name))
                            addAll(DownloadManager.labelList.map { it.label })
                        }.toTypedArray()
                        AlertDialog.Builder(requireContext())
                            .setTitle(R.string.default_download_label)
                            .setItems(items) { _, which ->
                                if (which == 0) {
                                    Settings.putHasDefaultDownloadLabel(false)
                                } else {
                                    Settings.putHasDefaultDownloadLabel(true)
                                    Settings.putDefaultDownloadLabel(if (which == 1) null else items[which])
                                }
                            }.show()
                        true
                    }
                    else -> false
                }
            }
        }
        initLabels()
        val drawerAdapter = DownloadLabelAdapter(inflater).apply { setHasStableIds(true) }
        labelAdapter = drawerAdapter
        val drawerRv = view.findViewById<EasyRecyclerView>(R.id.recycler_view_drawer).apply {
            layoutManager = LinearLayoutManager(context)
            addItemDecoration(
                LinearDividerItemDecoration(
                    LinearDividerItemDecoration.VERTICAL,
                    theme.resolveColor(R.attr.dividerColor),
                    LayoutUtils.dpToPx(requireContext(), 1f),
                ).apply { setShowLastDivider(true) },
            )
            adapter = drawerAdapter
        }
        labelItemTouchHelper = ItemTouchHelper(DownloadLabelItemTouchHelperCallback()).also {
            it.attachToRecyclerView(drawerRv)
        }
        return view
    }

    override fun onBackPressed() {
        val rv = recyclerView
        if (rv != null && rv.isInCustomChoice) {
            rv.outOfCustomChoiceMode()
        } else {
            super.onBackPressed()
        }
    }

    override fun onStartDragHandler() {
        setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED, GravityCompat.END)
    }

    override fun onEndDragHandler() {
        if (recyclerView?.isInCustomChoice == false) {
            setDrawerLockMode(DrawerLayout.LOCK_MODE_UNLOCKED, GravityCompat.END)
        }
    }

    override fun onClickPrimaryFab(view: FabLayout, fab: FloatingActionButton) {
        recyclerView?.takeIf { it.isInCustomChoice }?.outOfCustomChoiceMode()
    }

    override fun onClickSecondaryFab(view: FabLayout, fab: FloatingActionButton, position: Int) {
        val context = context ?: return
        val activity = mainActivity ?: return
        val rv = recyclerView ?: return
        if (position == 0) {
            rv.checkAll()
            return
        }
        val currentList = list ?: return
        val selectedInfos = mutableListOf<DownloadInfo>()
        rv.checkedItemPositions?.let { checked ->
            for (i in 0 until checked.size) {
                if (checked.valueAt(i)) {
                    selectedInfos.add(currentList[checked.keyAt(i)])
                }
            }
        }
        val gidList = LongList(selectedInfos.mapTo(mutableListOf()) { it.gid })
        when (position) {
            // Pin to top
            1 -> {
                val nowTimeStamp = System.currentTimeMillis()
                val infos = selectedInfos.asReversed()
                infos.forEachIndexed { i, info ->
                    info.time = nowTimeStamp + i
                }
                lifecycleScope.launchIO {
                    infos.forEach { EhDB.putDownloadInfo(it) }
                }
                rv.outOfCustomChoiceMode()
                updateForLabel()
            }
            // Start
            2 -> {
                val intent = Intent(activity, DownloadService::class.java).apply {
                    action = DownloadService.ACTION_START_RANGE
                    putExtra(DownloadService.KEY_GID_LIST, gidList)
                }
                ContextCompat.startForegroundService(activity, intent)
                rv.outOfCustomChoiceMode()
            }
            // Stop
            3 -> {
                DownloadManager.stopRangeDownload(gidList)
                rv.outOfCustomChoiceMode()
            }
            // Delete
            4 -> showDeleteRangeDialog(context, selectedInfos, gidList)
            // Move
            5 -> showMoveDialog(context, selectedInfos)
        }
    }

    private fun showDeleteRangeDialog(context: android.content.Context, downloadInfoList: List<DownloadInfo>, gidList: LongList) {
        val builder = CheckBoxDialogBuilder(
            context,
            getString(R.string.download_remove_dialog_message_2, gidList.size),
            getString(R.string.download_remove_dialog_check_text),
            Settings.removeImageFiles,
        )
        builder.setTitle(R.string.download_remove_dialog_title)
            .setPositiveButton(android.R.string.ok) { _, which ->
                if (which != DialogInterface.BUTTON_POSITIVE) return@setPositiveButton
                recyclerView?.outOfCustomChoiceMode()
                DownloadManager.deleteRangeDownload(gidList)
                val checked = builder.isChecked
                Settings.putRemoveImageFiles(checked)
                if (checked) {
                    val files = downloadInfoList.map { info ->
                        SpiderDen.getGalleryDownloadDir(info.gid).also {
                            DownloadManager.removeDownloadDirname(info.gid)
                        }
                    }
                    lifecycleScope.launchIO {
                        files.forEach { file ->
                            runCatching { file?.delete() }.onFailure { Log.w("DownloadsScene", "Unable to delete download files", it) }
                        }
                    }
                }
            }
            .show()
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun showMoveDialog(context: android.content.Context, downloadInfoList: List<DownloadInfo>) {
        val labelArray = buildList {
            add(getString(R.string.default_download_label_name))
            addAll(DownloadManager.labelList.mapNotNull { it.label })
        }.toTypedArray()
        AlertDialog.Builder(context)
            .setTitle(R.string.download_move_dialog_title)
            .setItems(labelArray) { _, which ->
                this@DownloadsScene.context ?: return@setItems
                recyclerView?.outOfCustomChoiceMode()
                val targetLabel = if (which == 0) null else labelArray[which]
                DownloadManager.changeLabel(downloadInfoList, targetLabel)
                labelAdapter?.notifyDataSetChanged()
            }
            .show()
    }

    override fun onAdd(info: DownloadInfo, list: List<DownloadInfo>, position: Int) {
        if (this.list !== list) return
        adapter?.notifyItemInserted(position)
        updateView()
    }

    override fun onUpdate(info: DownloadInfo, list: List<DownloadInfo>) {
        val index = this.list?.indexOf(info) ?: return
        if (index >= 0) {
            adapter?.notifyItemChanged(index, PAYLOAD_STATE)
        }
    }

    @SuppressLint("NotifyDataSetChanged")
    override fun onUpdateAll() {
        adapter?.notifyDataSetChanged()
    }

    @SuppressLint("NotifyDataSetChanged")
    override fun onReload() {
        adapter?.notifyDataSetChanged()
        updateView()
    }

    override fun onChange() {
        lifecycleScope.launchUI {
            label = null
            updateForLabel()
            updateView()
        }
    }

    override fun onRenameLabel(from: String, to: String) {
        if (label != from) return
        label = to
        updateForLabel()
        updateView()
    }

    override fun onRemove(info: DownloadInfo, list: List<DownloadInfo>, position: Int) {
        if (this.list !== list) return
        adapter?.notifyItemRemoved(position)
        updateView()
    }

    override fun onUpdateLabels() {
        // TODO
    }

    private fun bindForState(holder: DownloadHolder, info: DownloadInfo) {
        val context = context ?: return
        when (info.state) {
            DownloadInfo.STATE_NONE -> bindState(holder, info, context.getString(R.string.download_state_none))
            DownloadInfo.STATE_WAIT -> bindState(holder, info, context.getString(R.string.download_state_wait))
            DownloadInfo.STATE_DOWNLOAD -> bindProgress(holder, info)
            DownloadInfo.STATE_FAILED -> {
                val text = if (info.legacy <= 0) {
                    context.getString(R.string.download_state_failed)
                } else {
                    context.getString(R.string.download_state_failed_2, info.legacy)
                }
                bindState(holder, info, text)
            }
            DownloadInfo.STATE_FINISH -> bindState(holder, info, context.getString(R.string.download_state_finish))
        }
    }

    private fun bindState(holder: DownloadHolder, info: DownloadInfo, state: String) {
        holder.uploader.isVisible = true
        holder.rating.isVisible = true
        holder.category.isVisible = true
        holder.state.isVisible = true
        holder.progressBar.isVisible = false
        holder.percent.isVisible = false
        holder.speed.isVisible = false
        val running = info.state == DownloadInfo.STATE_WAIT || info.state == DownloadInfo.STATE_DOWNLOAD
        holder.start.isVisible = !running
        holder.stop.isVisible = running
        holder.state.text = state
        holder.move.isVisible = sort == 0 && type == -1
    }

    @SuppressLint("SetTextI18n")
    private fun bindProgress(holder: DownloadHolder, info: DownloadInfo) {
        holder.uploader.isVisible = false
        holder.rating.isVisible = false
        holder.category.isVisible = false
        holder.state.isVisible = false
        holder.progressBar.isVisible = true
        holder.percent.isVisible = true
        holder.speed.isVisible = true
        val running = info.state == DownloadInfo.STATE_WAIT || info.state == DownloadInfo.STATE_DOWNLOAD
        holder.start.isVisible = !running
        holder.stop.isVisible = running
        if (info.total <= 0 || info.finished < 0) {
            holder.percent.text = null
            holder.progressBar.isIndeterminate = true
        } else {
            holder.percent.text = "${info.finished}/${info.total}"
            holder.progressBar.isIndeterminate = false
            holder.progressBar.max = info.total
            holder.progressBar.progress = info.finished
        }
        val speed = info.speed.coerceAtLeast(0L)
        holder.speed.text = "${FileUtils.humanReadableByteCount(speed, false)}/S"
    }

    private inner class DownloadLabelHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val label: TextView = itemView.findViewById(R.id.tv_key)
        val option: ImageView = itemView.findViewById(R.id.iv_option)

        init {
            option.setOnLongClickListener {
                val helper = labelItemTouchHelper ?: return@setOnLongClickListener false
                if (bindingAdapterPosition < LABEL_OFFSET) return@setOnLongClickListener false
                helper.startDrag(this)
                true
            }
        }
    }

    private inner class DownloadLabelAdapter(private val inflater: LayoutInflater) : RecyclerView.Adapter<DownloadLabelHolder>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DownloadLabelHolder {
            val holder = DownloadLabelHolder(inflater.inflate(R.layout.item_drawer_list, parent, false))
            holder.itemView.setOnClickListener {
                val index = holder.bindingAdapterPosition
                val selected = if (index == 0) null else labels[index]
                if (selected != label) {
                    label = selected
                    updateForLabel()
                    updateView()
                    closeDrawer(GravityCompat.END)
                }
            }
            holder.itemView.setOnLongClickListener {
                val index = holder.bindingAdapterPosition
                if (index >= LABEL_OFFSET) {
                    PopupMenu(requireContext(), holder.option).apply {
                        inflate(R.menu.download_label_option)
                        setOnMenuItemClickListener { item ->
                            val targetLabel = labels[index]
                            when (item.itemId) {
                                R.id.menu_label_rename -> {
                                    showRenameLabelDialog(targetLabel)
                                    true
                                }
                                R.id.menu_label_remove -> {
                                    AlertDialog.Builder(requireContext())
                                        .setTitle(R.string.delete_label_title)
                                        .setMessage(getString(R.string.delete_label_message, targetLabel))
                                        .setPositiveButton(R.string.delete) { _, _ ->
                                            DownloadManager.deleteLabel(targetLabel)
                                            labels.removeAt(index)
                                            notifyItemRemoved(index)
                                        }
                                        .setNegativeButton(android.R.string.cancel, null)
                                        .show()
                                    true
                                }
                                else -> false
                            }
                        }
                        show()
                    }
                }
                true
            }
            return holder
        }

        @SuppressLint("SetTextI18n")
        override fun onBindViewHolder(holder: DownloadLabelHolder, position: Int) {
            val index = holder.bindingAdapterPosition
            val itemLabel = labels[index]
            val itemList = when (position) {
                0 -> DownloadManager.allDownloadInfoList
                1 -> DownloadManager.defaultDownloadInfoList
                else -> DownloadManager.getLabelDownloadInfoList(itemLabel)
            }
            holder.label.text = if (itemList != null) "$itemLabel [${itemList.size}]" else itemLabel
            holder.option.isVisible = position >= LABEL_OFFSET
        }

        override fun getItemId(position: Int): Long = (if (position < LABEL_OFFSET) position else labels[position].hashCode()).toLong()

        override fun getItemCount(): Int = labels.size
    }

    private inner class DownloadHolder(itemView: View) :
        RecyclerView.ViewHolder(itemView),
        View.OnClickListener {
        val thumb: LoadImageView = itemView.findViewById(R.id.thumb)
        val title: TextView = itemView.findViewById(R.id.title)
        val uploader: TextView = itemView.findViewById(R.id.uploader)
        val rating: SimpleRatingView = itemView.findViewById(R.id.rating)
        val category: TextView = itemView.findViewById(R.id.category)
        val start: View = itemView.findViewById(R.id.start)
        val stop: View = itemView.findViewById(R.id.stop)
        val move: View = itemView.findViewById(R.id.move)
        val state: TextView = itemView.findViewById(R.id.state)
        val progressBar: ProgressBar = itemView.findViewById(R.id.progress_bar)
        val percent: TextView = itemView.findViewById(R.id.percent)
        val speed: TextView = itemView.findViewById(R.id.speed)

        init {
            // TODO cancel on click listener when select items
            thumb.setOnClickListener(this)
            start.setOnClickListener(this)
            stop.setOnClickListener(this)
            move.setOnLongClickListener {
                val helper = itemTouchHelper ?: return@setOnLongClickListener false
                if (bindingAdapterPosition == RecyclerView.NO_POSITION) return@setOnLongClickListener false
                helper.startDrag(this)
                true
            }
        }

        override fun onClick(v: View) {
            context ?: return
            val activity = mainActivity ?: return
            val rv = recyclerView ?: return
            if (rv.isInCustomChoice) return
            val currentList = list ?: return
            val index = rv.getChildAdapterPosition(itemView)
            if (index !in currentList.indices) return
            val info = currentList[index]
            when (v) {
                thumb -> {
                    val args = Bundle().apply {
                        putString(GalleryDetailScene.KEY_ACTION, GalleryDetailScene.ACTION_GALLERY_INFO)
                        putParcelable(GalleryDetailScene.KEY_GALLERY_INFO, info)
                    }
                    startScene(Announcer(GalleryDetailScene::class.java, args, EnterGalleryDetailTransaction(thumb)))
                }
                start -> {
                    val intent = Intent(activity, DownloadService::class.java).apply {
                        action = DownloadService.ACTION_START
                        putExtra(DownloadService.KEY_GALLERY_INFO, info)
                    }
                    ContextCompat.startForegroundService(activity, intent)
                }
                stop -> DownloadManager.stopDownload(info.gid)
            }
        }
    }

    private inner class DownloadAdapter : RecyclerView.Adapter<DownloadHolder>() {
        private val listThumbWidth: Int
        private val listThumbHeight: Int

        init {
            @SuppressLint("InflateParams")
            val calculator = layoutInflater.inflate(R.layout.item_gallery_list_thumb_height, null)
            ViewUtils.measureView(calculator, 1024, ViewGroup.LayoutParams.WRAP_CONTENT)
            listThumbHeight = calculator.measuredHeight
            listThumbWidth = listThumbHeight * 2 / 3
        }

        override fun getItemId(position: Int): Long = list?.getOrNull(position)?.gid ?: 0L

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DownloadHolder {
            val holder = DownloadHolder(layoutInflater.inflate(R.layout.item_download, parent, false))
            holder.thumb.layoutParams = holder.thumb.layoutParams.apply {
                width = listThumbWidth
                height = listThumbHeight
            }
            return holder
        }

        override fun onBindViewHolder(holder: DownloadHolder, position: Int) {
            val info = list?.getOrNull(holder.bindingAdapterPosition) ?: return
            info.thumb?.let {
                holder.thumb.load(getThumbKey(info.gid), encodeMagicRequest(info), hardware = false)
            }
            holder.title.text = EhUtils.getSuitableTitle(info)
            holder.uploader.text = info.uploader
            holder.rating.rating = info.rating
            val category = holder.category
            val newCategoryText = EhUtils.getCategory(info.category)
            if (!newCategoryText.contentEquals(category.text)) {
                category.text = newCategoryText
                category.setBackgroundColor(EhUtils.getCategoryColor(info.category))
            }
            bindForState(holder, info)

            ViewCompat.setTransitionName(holder.thumb, TransitionNameFactory.getThumbTransitionName(info.gid))
            holder.itemView.setOnClickListener {
                val activity = mainActivity ?: return@setOnClickListener
                val rv = recyclerView ?: return@setOnClickListener
                val currentList = list ?: return@setOnClickListener
                val index = holder.bindingAdapterPosition
                if (rv.isInCustomChoice) {
                    rv.toggleItemChecked(index)
                } else {
                    currentList.getOrNull(index)?.let { item ->
                        lifecycleScope.launchIO { EhDB.putHistoryInfo(item) }
                        val intent = Intent(activity, GalleryActivity::class.java).apply {
                            action = GalleryActivity.ACTION_EH
                            putExtra(GalleryActivity.KEY_GALLERY_INFO, item)
                        }
                        startActivity(intent)
                    }
                }
            }
            holder.itemView.setOnLongClickListener {
                val rv = recyclerView ?: return@setOnLongClickListener false
                if (!rv.isInCustomChoice) {
                    rv.intoCustomChoiceMode()
                }
                rv.toggleItemChecked(holder.bindingAdapterPosition)
                true
            }
        }

        override fun onBindViewHolder(
            holder: DownloadHolder,
            position: Int,
            payloads: MutableList<Any>,
        ) {
            if (payloads.any { it == PAYLOAD_STATE }) {
                list?.getOrNull(position)?.let { bindForState(holder, it) }
            } else {
                super.onBindViewHolder(holder, position, payloads)
            }
        }

        override fun getItemCount(): Int = list?.size ?: 0
    }

    private inner class DownloadChoiceListener : CustomChoiceListener {
        override fun onIntoCustomChoice(view: EasyRecyclerView) {
            fabLayout?.isExpanded = true
            setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED, GravityCompat.START)
            setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED, GravityCompat.END)
        }

        override fun onOutOfCustomChoice(view: EasyRecyclerView) {
            fabLayout?.isExpanded = false
            setDrawerLockMode(DrawerLayout.LOCK_MODE_UNLOCKED, GravityCompat.START)
            setDrawerLockMode(DrawerLayout.LOCK_MODE_UNLOCKED, GravityCompat.END)
        }

        override fun onItemCheckedStateChanged(
            view: EasyRecyclerView,
            position: Int,
            id: Long,
            checked: Boolean,
        ) {
            if (view.checkedItemCount == 0) {
                view.outOfCustomChoiceMode()
            }
        }
    }

    private fun validateLabelName(builder: EditTextDialogBuilder): String? {
        val text = builder.text
        val error = when {
            text.isEmpty() -> R.string.label_text_is_empty
            text == getString(R.string.download_all) || text == getString(R.string.default_download_label_name) -> R.string.label_text_is_invalid
            DownloadManager.containLabel(text) -> R.string.label_text_exist
            else -> null
        }
        builder.setError(error?.let(::getString))
        return if (error == null) text else null
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun showRenameLabelDialog(originalLabel: String) {
        val builder = EditTextDialogBuilder(
            requireContext(),
            originalLabel,
            getString(R.string.download_labels),
        ).apply {
            setTitle(R.string.rename_label_title)
            setPositiveButton(android.R.string.ok, null)
        }
        val dialog = builder.show()
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            context ?: return@setOnClickListener
            val text = validateLabelName(builder) ?: return@setOnClickListener
            dialog.dismiss()
            DownloadManager.renameLabel(originalLabel, text)
            labelAdapter?.let {
                initLabels()
                it.notifyDataSetChanged()
            }
        }
    }

    private fun showNewLabelDialog() {
        val builder = EditTextDialogBuilder(
            requireContext(),
            null,
            getString(R.string.download_labels),
        ).apply {
            setTitle(R.string.new_label_title)
            setPositiveButton(android.R.string.ok, null)
        }
        val dialog = builder.show()
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            context ?: return@setOnClickListener
            val text = validateLabelName(builder) ?: return@setOnClickListener
            dialog.dismiss()
            DownloadManager.addLabel(text)
            initLabels()
            labelAdapter?.notifyItemInserted(labels.size - 1)
        }
    }

    private inner class DownloadLabelItemTouchHelperCallback : ItemTouchHelper.Callback() {
        private var dragStartPos = RecyclerView.NO_POSITION
        private var dragEndPos = RecyclerView.NO_POSITION

        override fun getMovementFlags(
            recyclerView: RecyclerView,
            viewHolder: RecyclerView.ViewHolder,
        ): Int = if (viewHolder.bindingAdapterPosition < LABEL_OFFSET) {
            makeMovementFlags(0, 0)
        } else {
            makeMovementFlags(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0)
        }

        override fun isLongPressDragEnabled(): Boolean = false

        override fun onMove(
            recyclerView: RecyclerView,
            viewHolder: RecyclerView.ViewHolder,
            target: RecyclerView.ViewHolder,
        ): Boolean {
            val fromPosition = viewHolder.bindingAdapterPosition
            val toPosition = target.bindingAdapterPosition
            if (fromPosition == toPosition || toPosition < LABEL_OFFSET) return false
            if (dragStartPos == RecyclerView.NO_POSITION) {
                dragStartPos = fromPosition
            }
            dragEndPos = toPosition
            DownloadManager.moveLabelInMemory(fromPosition - LABEL_OFFSET, toPosition - LABEL_OFFSET)
            labels.add(toPosition, labels.removeAt(fromPosition))
            labelAdapter?.notifyItemMoved(fromPosition, toPosition)
            return true
        }

        override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
            super.clearView(recyclerView, viewHolder)
            if (dragStartPos != RecyclerView.NO_POSITION && dragEndPos != RecyclerView.NO_POSITION && dragStartPos != dragEndPos) {
                DownloadManager.commitMoveLabel(dragStartPos - LABEL_OFFSET, dragEndPos - LABEL_OFFSET)
            }
            dragStartPos = RecyclerView.NO_POSITION
            dragEndPos = RecyclerView.NO_POSITION
        }

        override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {}
    }

    private inner class DownloadItemTouchHelperCallback : ItemTouchHelper.Callback() {
        private var dragStartPos = RecyclerView.NO_POSITION
        private var dragEndPos = RecyclerView.NO_POSITION

        override fun getMovementFlags(
            recyclerView: RecyclerView,
            viewHolder: RecyclerView.ViewHolder,
        ): Int = makeMovementFlags(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0)

        override fun isLongPressDragEnabled(): Boolean = false

        override fun canDropOver(
            recyclerView: RecyclerView,
            current: RecyclerView.ViewHolder,
            target: RecyclerView.ViewHolder,
        ): Boolean {
            // Keep the staggered grid's first child as its anchor until scrolling reveals the previous row.
            return target.itemView !== recyclerView.layoutManager?.getChildAt(0) || !recyclerView.canScrollVertically(-1)
        }

        override fun onMove(
            recyclerView: RecyclerView,
            viewHolder: RecyclerView.ViewHolder,
            target: RecyclerView.ViewHolder,
        ): Boolean {
            val fromPosition = viewHolder.bindingAdapterPosition
            val toPosition = target.bindingAdapterPosition
            if (fromPosition == toPosition) return false
            if (dragStartPos == RecyclerView.NO_POSITION) {
                dragStartPos = fromPosition
            }
            dragEndPos = toPosition
            when (label) {
                null -> DownloadManager.moveDownloadInMemory(fromPosition, toPosition)
                getString(R.string.default_download_label_name) -> DownloadManager.moveDownloadInMemory(null, fromPosition, toPosition)
                else -> DownloadManager.moveDownloadInMemory(label, fromPosition, toPosition)
            }
            adapter?.notifyItemMoved(fromPosition, toPosition)
            return true
        }

        override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
            super.clearView(recyclerView, viewHolder)
            if (dragStartPos != RecyclerView.NO_POSITION && dragEndPos != RecyclerView.NO_POSITION && dragStartPos != dragEndPos) {
                when (label) {
                    null -> DownloadManager.commitMoveDownload(dragStartPos, dragEndPos)
                    getString(R.string.default_download_label_name) -> DownloadManager.commitMoveDownload(null, dragStartPos, dragEndPos)
                    else -> DownloadManager.commitMoveDownload(label, dragStartPos, dragEndPos)
                }
            }
            dragStartPos = RecyclerView.NO_POSITION
            dragEndPos = RecyclerView.NO_POSITION
        }

        override fun onMoved(
            recyclerView: RecyclerView,
            viewHolder: RecyclerView.ViewHolder,
            fromPos: Int,
            target: RecyclerView.ViewHolder,
            toPos: Int,
            x: Int,
            y: Int,
        ) {
            // Keep edge scrolling incremental instead of jumping to the swap target.
        }

        override fun interpolateOutOfBoundsScroll(
            recyclerView: RecyclerView,
            viewSize: Int,
            viewSizeOutOfBounds: Int,
            totalSize: Int,
            msSinceStartScroll: Long,
        ): Int {
            if (viewSizeOutOfBounds == 0 || viewSize == 0) return 0
            val direction = if (viewSizeOutOfBounds > 0) 1 else -1
            val outOfBoundsRatio = (abs(viewSizeOutOfBounds).toFloat() / viewSize).coerceAtMost(1f)
            val edgeFactor = outOfBoundsRatio * (2f - outOfBoundsRatio)
            val timeFactor = (msSinceStartScroll / 2000f).coerceIn(0.25f, 1f)
            val baseSpeed = if (direction < 0) 2f * (edgeFactor * 4f).coerceAtMost(1f) else 2f
            val speed = baseSpeed + 7f * edgeFactor * timeFactor
            return direction * LayoutUtils.dpToPx(recyclerView.context, speed).coerceAtLeast(1)
        }

        override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {}
    }

    companion object {
        const val KEY_GID = "gid"
        const val KEY_ACTION = "action"
        const val ACTION_CLEAR_DOWNLOAD_SERVICE = "clear_download_service"
        private val PATTERN_AUTHOR = Regex("^(?:\\([^\\[\\]()]+\\))?\\s*\\[([^\\[\\]]+)]")
        private val PATTERN_NAME = Regex("^(?:\\([^\\[\\]()]+\\))?\\s*(?:\\[[^\\[\\]]+])?\\s*(.+)")
        private const val KEY_LABEL = "label"
        private const val LABEL_OFFSET = 2
        private const val PAYLOAD_STATE = 0

        private fun getAuthor(title: String): String = PATTERN_AUTHOR.find(title)?.groupValues?.get(1)?.trim().orEmpty()

        private fun getName(title: String): String = PATTERN_NAME.find(title)?.groupValues?.get(1)?.trim() ?: title
    }
}
