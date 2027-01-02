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
import android.content.res.Resources
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.Toolbar
import androidx.core.util.size
import androidx.core.view.GravityCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsAnimationCompat
import androidx.drawerlayout.widget.DrawerLayout
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.datepicker.CalendarConstraints
import com.google.android.material.datepicker.CompositeDateValidator
import com.google.android.material.datepicker.DateValidatorPointBackward
import com.google.android.material.datepicker.DateValidatorPointForward
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.hippo.drawable.AddDeleteDrawable
import com.hippo.drawable.DrawerArrowDrawable
import com.hippo.easyrecyclerview.EasyRecyclerView
import com.hippo.easyrecyclerview.EasyRecyclerView.CustomChoiceListener
import com.hippo.easyrecyclerview.FastScroller.OnDragHandlerListener
import com.hippo.easyrecyclerview.LinearDividerItemDecoration
import com.hippo.ehviewer.EhDB
import com.hippo.ehviewer.R
import com.hippo.ehviewer.Settings
import com.hippo.ehviewer.WindowInsetsAnimationHelper
import com.hippo.ehviewer.client.EhClient
import com.hippo.ehviewer.client.EhRequest
import com.hippo.ehviewer.client.EhUrl
import com.hippo.ehviewer.client.data.FavListUrlBuilder
import com.hippo.ehviewer.client.data.GalleryInfo
import com.hippo.ehviewer.client.parser.FavoritesParser
import com.hippo.ehviewer.ui.dialog.CommonOperations
import com.hippo.ehviewer.widget.GalleryInfoContentHelper
import com.hippo.ehviewer.widget.SearchBar
import com.hippo.scene.Announcer
import com.hippo.util.getParcelableCompat
import com.hippo.util.launchIO
import com.hippo.util.toEpochMillis
import com.hippo.util.withUIContext
import com.hippo.widget.ContentLayout
import com.hippo.widget.FabLayout
import com.hippo.widget.FabLayout.OnClickFabListener
import com.hippo.widget.FabLayout.OnExpandListener
import com.hippo.widget.SearchBarMover
import com.hippo.yorozuya.LayoutUtils
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.todayIn
import rikka.core.res.resolveColor

@SuppressLint("NotifyDataSetChanged", "RtlHardcoded")
class FavoritesScene :
    BaseScene(),
    OnDragHandlerListener,
    SearchBarMover.Helper,
    SearchBar.Helper,
    OnClickFabListener,
    OnExpandListener,
    CustomChoiceListener {
    // For modify action
    private val modifyGiList = mutableListOf<GalleryInfo>()
    var current = 0 // -1 for error
    var limit = 0 // -1 for error
    private var recyclerView: EasyRecyclerView? = null
    private var searchBar: SearchBar? = null
    private var fabLayout: FabLayout? = null
    private var adapter: FavoritesAdapter? = null
    private var helper: FavoritesHelper? = null
    private var searchBarMover: SearchBarMover? = null
    private var leftDrawable: DrawerArrowDrawable? = null
    private var actionFabDrawable: AddDeleteDrawable? = null
    private var drawerLayout: DrawerLayout? = null
    private var drawerAdapter: FavDrawerAdapter? = null
    private var favCatArray: Array<String>? = Settings.favCat
    private var favCountArray: IntArray? = Settings.favCount
    private var urlBuilder = FavListUrlBuilder()
    private var showNormalFabsJob: Job? = null
    private var favLocalCount = 0
    private var favCountSum = 0
    private var hasFirstRefresh = false
    private var searchMode = false

    // Avoid unnecessary search bar update
    private var oldFavCat: String? = null
    private var oldKeyword: String? = null

    // For modify action
    private var enableModify = false
    private var modifyAdd = false
    private var modifyFavCat = 0
    private var favSlot = -2

    override fun getNavCheckedItem(): Int = R.id.nav_favourite

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        favLocalCount = Settings.favLocalCount
        favCountSum = Settings.favCloudCount
        if (savedInstanceState == null) {
            onInit()
        } else {
            onRestore(savedInstanceState)
        }
    }

    override fun onResume() {
        super.onResume()
        adapter?.type = Settings.listMode
    }

    private fun onInit() {
        urlBuilder = FavListUrlBuilder().apply { favCat = Settings.recentFavCat }
        searchMode = false
    }

    private fun onRestore(savedInstanceState: Bundle) {
        urlBuilder = savedInstanceState.getParcelableCompat(KEY_URL_BUILDER) ?: FavListUrlBuilder()
        searchMode = savedInstanceState.getBoolean(KEY_SEARCH_MODE)
        hasFirstRefresh = savedInstanceState.getBoolean(KEY_HAS_FIRST_REFRESH)
        favCountArray = savedInstanceState.getIntArray(KEY_FAV_COUNT_ARRAY)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        val shouldRefreshAgain = helper?.shownViewIndex == 1
        outState.putBoolean(KEY_HAS_FIRST_REFRESH, !shouldRefreshAgain && hasFirstRefresh)
        outState.putParcelable(KEY_URL_BUILDER, urlBuilder)
        outState.putBoolean(KEY_SEARCH_MODE, searchMode)
        outState.putIntArray(KEY_FAV_COUNT_ARRAY, favCountArray)
    }

    override fun onDestroy() {
        super.onDestroy()
        favCatArray = null
        favCountArray = null
        favCountSum = 0
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val view = inflater.inflate(R.layout.scene_favorites, container, false)
        val context = requireContext()
        val contentLayout = view.findViewById<ContentLayout>(R.id.content_layout)
        val activity = requireNotNull(mainActivity)
        drawerLayout = activity.findViewById(R.id.draw_view)
        val rv = contentLayout.recyclerView.also { recyclerView = it }
        val fastScroller = contentLayout.fastScroller
        val bar = view.findViewById<SearchBar>(R.id.search_bar).also { searchBar = it }
        val fab = view.findViewById<FabLayout>(R.id.fab_layout).also { fabLayout = it }

        ViewCompat.setWindowInsetsAnimationCallback(
            view,
            WindowInsetsAnimationHelper(
                WindowInsetsAnimationCompat.Callback.DISPATCH_MODE_STOP,
                fab,
            ),
        )
        val paddingTopSB = resources.getDimensionPixelOffset(R.dimen.gallery_padding_top_search_bar)
        val favHelper = FavoritesHelper().apply {
            setEmptyString(resources.getString(R.string.gallery_list_empty_hit))
        }
        helper = favHelper
        contentLayout.apply {
            setHelper(favHelper)
            fastScroller.setOnDragHandlerListener(this@FavoritesScene)
            setFitPaddingTop(paddingTopSB)
        }
        adapter = FavoritesAdapter(inflater, resources, rv, Settings.listMode)
        rv.apply {
            clipToPadding = false
            clipChildren = false
            setChoiceMode(EasyRecyclerView.CHOICE_MODE_MULTIPLE_CUSTOM)
            setCustomCheckedListener(this@FavoritesScene)
        }
        fastScroller.setPadding(
            fastScroller.paddingLeft,
            fastScroller.paddingTop + paddingTopSB,
            fastScroller.paddingRight,
            fastScroller.paddingBottom,
        )
        val arrowDrawable = DrawerArrowDrawable(context, theme.resolveColor(android.R.attr.colorControlNormal))
        leftDrawable = arrowDrawable
        bar.apply {
            setLeftDrawable(arrowDrawable)
            AppCompatResources.getDrawable(context, R.drawable.v_magnify_x24)?.let(::setRightDrawable)
            setHelper(this@FavoritesScene)
            setAllowEmptySearch(false)
        }
        updateSearchBar()
        updateJumpFab()
        searchBarMover = SearchBarMover(this, bar, rv)
        val fabDrawable = AddDeleteDrawable(context, context.getColor(R.color.primary_drawable_dark))
        actionFabDrawable = fabDrawable
        fab.apply {
            primaryFab?.setImageDrawable(fabDrawable)
            setExpanded(expanded = false, animation = false)
            setAutoCancel(true)
            setHidePrimaryFab(false)
            setOnClickFabListener(this@FavoritesScene)
            setOnExpandListener(this@FavoritesScene)
        }
        addAboveSnackView(fab)

        // Restore search mode
        if (searchMode) {
            searchMode = false
            enterSearchMode(false)
        }

        // Only refresh for the first time
        if (!hasFirstRefresh) {
            hasFirstRefresh = true
            favHelper.firstRefresh()
        }
        return view
    }

    // keyword of urlBuilder, fav cat of urlBuilder, favCatArray.
    // They changed, call it
    private fun updateSearchBar() {
        context ?: return
        val bar = searchBar ?: return
        val cats = favCatArray ?: return

        // Update title
        val favCatName = when (val favCat = urlBuilder.favCat) {
            in 0..9 -> cats[favCat]
            FavListUrlBuilder.FAV_CAT_LOCAL -> getString(R.string.local_favorites)
            else -> getString(R.string.cloud_favorites)
        }
        val keyword = urlBuilder.keyword
        if (keyword.isNullOrEmpty()) {
            if (favCatName != oldFavCat) {
                bar.setTitle(getString(R.string.favorites_title, favCatName))
            }
        } else if (favCatName != oldFavCat || keyword != oldKeyword) {
            bar.setTitle(getString(R.string.favorites_title_2, favCatName, keyword))
        }

        // Update hint
        if (favCatName != oldFavCat) {
            bar.setEditTextHint(getString(R.string.favorites_search_bar_hint, favCatName))
        }
        oldFavCat = favCatName
        oldKeyword = keyword

        // Save recent fav cat
        Settings.putRecentFavCat(urlBuilder.favCat)
    }

    // Hide jump fab on local fav cat
    private fun updateJumpFab() {
        val showJump = urlBuilder.favCat != FavListUrlBuilder.FAV_CAT_LOCAL
        fabLayout?.apply {
            setSecondaryFabVisibilityAt(1, showJump)
            setSecondaryFabVisibilityAt(2, showJump)
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        helper?.let {
            it.destroy()
            if (it.shownViewIndex == 1) {
                hasFirstRefresh = false
            }
        }
        recyclerView?.stopScroll()
        recyclerView = null
        fabLayout?.let(::removeAboveSnackView)
        fabLayout = null
        adapter = null
        searchBar = null
        searchBarMover = null
        leftDrawable = null
        oldFavCat = null
        oldKeyword = null
    }

    override fun onCreateDrawerView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val view = inflater.inflate(R.layout.drawer_list_rv, container, false)
        val context = requireContext()
        view.findViewById<Toolbar>(R.id.toolbar).apply {
            setTitle(R.string.collections)
            inflateMenu(R.menu.drawer_favorites)
            setOnMenuItemClickListener { item ->
                if (item.itemId == R.id.action_default_favorites_slot) {
                    val items = buildList {
                        add(getString(R.string.let_me_select))
                        add(getString(R.string.local_favorites))
                        addAll(Settings.favCat)
                    }.toTypedArray()
                    AlertDialog.Builder(context)
                        .setTitle(R.string.default_favorites_collection)
                        .setItems(items) { _, which ->
                            Settings.putDefaultFavSlot(which - 2)
                            if (which == 0) {
                                Settings.putNeverAddFavNotes(false)
                            }
                        }
                        .show()
                    true
                } else {
                    false
                }
            }
        }
        val favDrawerAdapter = FavDrawerAdapter(inflater).also { drawerAdapter = it }
        view.findViewById<EasyRecyclerView>(R.id.recycler_view_drawer).apply {
            layoutManager = LinearLayoutManager(context)
            addItemDecoration(
                LinearDividerItemDecoration(
                    LinearDividerItemDecoration.VERTICAL,
                    theme.resolveColor(R.attr.dividerColor),
                    LayoutUtils.dpToPx(context, 1f),
                ).apply { setShowLastDivider(true) },
            )
            adapter = favDrawerAdapter
        }
        return view
    }

    override fun onDestroyDrawerView() {
        super.onDestroyDrawerView()
        drawerAdapter = null
    }

    override fun localBackAction(): (() -> Unit)? = when {
        recyclerView?.isInCustomChoice == true -> ({ recyclerView?.outOfCustomChoiceMode() })
        fabLayout?.isExpanded == true -> ({ fabLayout?.toggle() })
        searchMode -> ::exitSearchMode
        else -> null
    }

    override fun onStartDragHandler() {
        setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED, GravityCompat.END)
    }

    override fun onEndDragHandler() {
        if (recyclerView?.isInCustomChoice == false) {
            setDrawerLockMode(DrawerLayout.LOCK_MODE_UNLOCKED, GravityCompat.END)
        }
        searchBarMover?.returnSearchBarPosition()
    }

    fun onItemClick(view: View, position: Int): Boolean {
        val rv = recyclerView
        val currentHelper = helper
        if (drawerLayout?.isDrawerOpen(GravityCompat.END) == true) {
            if (rv?.isInCustomChoice == true || currentHelper == null) return false
            // Local favorite position is 0, All favorite position is 1, so position - 2 is OK
            val newFavCat = position - 2
            if (urlBuilder.favCat == newFavCat) return true
            exitSearchMode()
            urlBuilder.keyword = null
            urlBuilder.favCat = newFavCat
            updateSearchBar()
            updateJumpFab()
            currentHelper.refresh()
            closeDrawer(GravityCompat.END)
        } else if (rv?.isInCustomChoice == true) {
            rv.toggleItemChecked(position)
        } else if (currentHelper != null) {
            val gi = currentHelper.dataAt(position) ?: return false
            val args = Bundle().apply {
                putString(GalleryDetailScene.KEY_ACTION, GalleryDetailScene.ACTION_GALLERY_INFO)
                putParcelable(GalleryDetailScene.KEY_GALLERY_INFO, gi)
            }
            val announcer = Announcer(
                GalleryDetailScene::class.java,
                args,
                view.findViewById<View>(R.id.thumb)?.let(::EnterGalleryDetailTransaction),
            )
            startScene(announcer)
        }
        return true
    }

    fun onItemLongClick(position: Int) {
        val rv = recyclerView ?: return
        if (!searchMode) {
            if (!rv.isInCustomChoice) {
                rv.intoCustomChoiceMode()
            }
            rv.toggleItemChecked(position)
        }
    }

    // SearchBarMover.Helper
    override fun isValidView(recyclerView: RecyclerView): Boolean = recyclerView == this.recyclerView

    // SearchBarMover.Helper
    override fun getValidRecyclerView(): RecyclerView? = recyclerView

    // SearchBarMover.Helper
    override fun forceShowSearchBar(): Boolean = false

    // SearchBar.Helper
    override fun onClickTitle() {
        if (recyclerView?.isInCustomChoice == true) return
        if (!searchMode) {
            enterSearchMode(true)
        }
    }

    // SearchBar.Helper
    override fun onClickLeftIcon() {
        if (recyclerView?.isInCustomChoice == true) return
        if (searchMode) {
            exitSearchMode()
        } else {
            toggleDrawer(GravityCompat.START)
        }
    }

    // SearchBar.Helper
    override fun onClickRightIcon() {
        if (recyclerView?.isInCustomChoice == true) return
        if (!searchMode) {
            enterSearchMode(true)
        } else {
            searchBar?.let { bar ->
                if (bar.getEditText().length() == 0) {
                    exitSearchMode()
                } else {
                    bar.applySearch()
                }
            }
        }
    }

    // SearchBar.Helper
    override fun onSearchEditTextClick() {}

    // SearchBar.Helper
    override fun onApplySearch(query: String) {
        if (recyclerView?.isInCustomChoice == true) return
        val currentHelper = helper ?: return
        exitSearchMode()
        urlBuilder.keyword = query
        updateSearchBar()
        currentHelper.refresh()
    }

    // SearchBar.Helper
    override fun onSearchEditTextBackPressed() {
        navigateBack()
    }

    // SearchBar.Helper
    override fun onReceiveContent(uri: Uri?) {}

    override fun onExpand(expanded: Boolean) {
        updateBackHandling()
        if (expanded) {
            actionFabDrawable?.setDelete(ANIMATE_TIME)
        } else {
            actionFabDrawable?.setAdd(ANIMATE_TIME)
        }
    }

    override fun onClickPrimaryFab(view: FabLayout, fab: FloatingActionButton) {
        val rv = recyclerView ?: return
        val layout = fabLayout ?: return
        if (rv.isInCustomChoice) {
            rv.outOfCustomChoiceMode()
        } else {
            layout.toggle()
        }
    }

    private fun showGoToDialog() {
        context ?: return
        helper ?: return
        val initialMillis = LocalDate(2007, 3, 21).toEpochMillis()
        val yesterdayMillis = Clock.System.todayIn(TimeZone.UTC).minus(1, DateTimeUnit.DAY).toEpochMillis()
        val constraints = CalendarConstraints.Builder()
            .setStart(initialMillis)
            .setEnd(yesterdayMillis)
            .setValidator(
                CompositeDateValidator.allOf(
                    listOf(
                        DateValidatorPointForward.from(initialMillis),
                        DateValidatorPointBackward.before(yesterdayMillis),
                    ),
                ),
            )
            .build()
        val datePicker = MaterialDatePicker.Builder.datePicker()
            .setCalendarConstraints(constraints)
            .setTitleText(R.string.go_to)
            .setSelection(yesterdayMillis)
            .build()
        datePicker.show(requireActivity().supportFragmentManager, "date-picker")
        datePicker.addOnPositiveButtonClickListener { v ->
            if (v != null) {
                helper?.goTo(v, true)
            }
        }
    }

    override fun onClickSecondaryFab(view: FabLayout, fab: FloatingActionButton, position: Int) {
        val context = context ?: return
        val rv = recyclerView ?: return
        val currentHelper = helper ?: return
        if (!rv.isInCustomChoice) {
            when (position) {
                0 -> openDrawer(GravityCompat.END) // Open right
                1 -> showGoToDialog() // Go to
                2 -> currentHelper.goTo("1-0", false) // Last page
                3 -> currentHelper.refresh() // Refresh
            }
            view.isExpanded = false
            return
        }
        modifyGiList.clear()
        rv.checkedItemPositions?.let { checked ->
            for (i in 0 until checked.size) {
                if (checked.valueAt(i)) {
                    currentHelper.dataAt(checked.keyAt(i))?.let(modifyGiList::add)
                }
            }
        }
        when (position) {
            4 -> rv.checkAll() // Check all
            5 -> { // Download
                mainActivity?.let { CommonOperations.startDownload(it, modifyGiList, false) }
                modifyGiList.clear()
                if (rv.isInCustomChoice) {
                    rv.outOfCustomChoiceMode()
                }
            }
            6 -> showDeleteDialog(context) // Delete
            7 -> showMoveDialog(context) // Move
        }
    }

    private fun showDeleteDialog(context: Context) {
        AlertDialog.Builder(context)
            .setTitle(R.string.delete_favorites_dialog_title)
            .setMessage(getString(R.string.delete_favorites_dialog_message, modifyGiList.size))
            .setPositiveButton(android.R.string.ok) { _, which ->
                if (which != DialogInterface.BUTTON_POSITIVE) return@setPositiveButton
                val rv = recyclerView ?: return@setPositiveButton
                val currentHelper = helper ?: return@setPositiveButton
                rv.outOfCustomChoiceMode()
                favSlot = -2
                if (urlBuilder.favCat == FavListUrlBuilder.FAV_CAT_LOCAL) {
                    val gidArray = modifyGiList.map { it.gid }.toLongArray()
                    modifyGiList.clear()
                    lifecycleScope.launchIO {
                        EhDB.removeLocalFavorites(gidArray)
                        gidArray.forEach { gid -> EhDB.updateHistoryFavSlot(gid, favSlot) }
                        withUIContext { currentHelper.refresh() }
                    }
                } else {
                    enableModify = true
                    modifyFavCat = -1
                    modifyAdd = false
                    currentHelper.refresh()
                }
            }
            .setOnCancelListener { modifyGiList.clear() }
            .show()
    }

    private fun showMoveDialog(context: Context) {
        // First is local favorite, the other 10 is cloud favorite
        val array = buildList {
            add(getString(R.string.local_favorites))
            addAll(Settings.favCat)
        }.toTypedArray()
        AlertDialog.Builder(context)
            .setTitle(R.string.move_favorites_dialog_title)
            .setItems(array) { _, which ->
                val rv = recyclerView ?: return@setItems
                val currentHelper = helper ?: return@setItems
                val srcCat = urlBuilder.favCat
                val dstCat = if (which == 0) FavListUrlBuilder.FAV_CAT_LOCAL else which - 1
                if (srcCat == dstCat) return@setItems
                rv.outOfCustomChoiceMode()
                when {
                    srcCat == FavListUrlBuilder.FAV_CAT_LOCAL -> {
                        val gidArray = modifyGiList.map { it.gid }.toLongArray()
                        enableModify = true
                        modifyFavCat = dstCat
                        modifyAdd = true
                        favSlot = dstCat
                        lifecycleScope.launchIO {
                            EhDB.removeLocalFavorites(gidArray)
                            withUIContext { currentHelper.refresh() }
                        }
                        return@setItems
                    }
                    dstCat == FavListUrlBuilder.FAV_CAT_LOCAL -> {
                        val toPut = modifyGiList.toList()
                        enableModify = true
                        modifyFavCat = -1
                        modifyAdd = false
                        favSlot = -1
                        lifecycleScope.launchIO {
                            EhDB.putLocalFavorites(toPut)
                            withUIContext { currentHelper.refresh() }
                        }
                        return@setItems
                    }
                    else -> {
                        enableModify = true
                        modifyFavCat = dstCat
                        modifyAdd = false
                        favSlot = dstCat
                    }
                }
                currentHelper.refresh()
            }
            .setOnCancelListener { modifyGiList.clear() }
            .show()
    }

    private fun showNormalFabs() {
        showNormalFabsJob?.cancel()
        showNormalFabsJob = lifecycleScope.launch {
            delay(300.milliseconds)
            fabLayout?.apply {
                updateJumpFab() // Index: 1, 2
                setSecondaryFabVisibilityAt(0, true)
                setSecondaryFabVisibilityAt(3, true)
                setSecondaryFabVisibilityAt(4, false)
                setSecondaryFabVisibilityAt(5, false)
                setSecondaryFabVisibilityAt(6, false)
                setSecondaryFabVisibilityAt(7, false)
            }
        }
    }

    private fun showSelectionFabs() {
        showNormalFabsJob?.cancel()
        fabLayout?.apply {
            setSecondaryFabVisibilityAt(0, false)
            setSecondaryFabVisibilityAt(1, false)
            setSecondaryFabVisibilityAt(2, false)
            setSecondaryFabVisibilityAt(3, false)
            setSecondaryFabVisibilityAt(4, true)
            setSecondaryFabVisibilityAt(5, true)
            setSecondaryFabVisibilityAt(6, true)
            setSecondaryFabVisibilityAt(7, true)
        }
    }

    override fun onIntoCustomChoice(view: EasyRecyclerView) {
        updateBackHandling()
        fabLayout?.let { fab ->
            showSelectionFabs()
            fab.setAutoCancel(false)
            // Delay expanding action to make layout work fine
            fab.post { fab.isExpanded = true }
        }
        helper?.setRefreshLayoutEnable(false)
        setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED, GravityCompat.START)
        setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED, GravityCompat.END)
    }

    override fun onOutOfCustomChoice(view: EasyRecyclerView) {
        updateBackHandling()
        fabLayout?.let { fab ->
            showNormalFabs()
            fab.setAutoCancel(true)
            fab.isExpanded = false
        }
        helper?.setRefreshLayoutEnable(true)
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

    private fun enterSearchMode(animation: Boolean) {
        if (searchMode) return
        val bar = searchBar ?: return
        val mover = searchBarMover ?: return
        val drawable = leftDrawable ?: return
        searchMode = true
        updateBackHandling()
        bar.setState(SearchBar.STATE_SEARCH_LIST, animation)
        mover.returnSearchBarPosition(animation)
        drawable.setArrow(ANIMATE_TIME)
    }

    private fun exitSearchMode() {
        if (!searchMode) return
        val bar = searchBar ?: return
        val mover = searchBarMover ?: return
        val drawable = leftDrawable ?: return
        searchMode = false
        updateBackHandling()
        bar.setState(SearchBar.STATE_NORMAL, true)
        mover.returnSearchBarPosition()
        drawable.setMenu(ANIMATE_TIME)
    }

    private fun onGetFavoritesSuccess(result: FavoritesParser.Result, taskId: Int) {
        val currentHelper = helper ?: return
        if (!currentHelper.isCurrentTask(taskId)) return
        favCatArray?.let { System.arraycopy(result.catArray, 0, it, 0, 10) }
        val counts = result.countArray
        favCountArray = counts
        favCountSum = counts.take(10).sum()
        Settings.putFavCloudCount(favCountSum)
        updateSearchBar()
        currentHelper.onGetPageData(taskId, 0, 0, result.prev, result.next, result.galleryInfoList)
        drawerAdapter?.notifyDataSetChanged()
    }

    private fun onGetFavoritesFailure(e: Exception, taskId: Int) {
        helper?.takeIf { it.isCurrentTask(taskId) }?.onGetException(taskId, e)
    }

    private fun onGetFavoritesLocal(keyword: String?, taskId: Int) {
        val currentHelper = helper ?: return
        if (!currentHelper.isCurrentTask(taskId)) return
        lifecycleScope.launchIO {
            val list = if (keyword.isNullOrEmpty()) {
                EhDB.getAllLocalFavorites()
            } else {
                EhDB.searchLocalFavorites(keyword)
            }
            withUIContext {
                if (!currentHelper.isCurrentTask(taskId)) return@withUIContext
                currentHelper.onGetPageData(taskId, if (list.isEmpty()) 0 else 1, 0, null, null, list)
                if (keyword.isNullOrEmpty()) {
                    favLocalCount = list.size
                    Settings.putFavLocalCount(favLocalCount)
                    drawerAdapter?.notifyDataSetChanged()
                }
            }
        }
    }

    private fun updateHistoryFavSlot(gidArray: LongArray?, slot: Int) {
        gidArray ?: return
        lifecycleScope.launchIO {
            gidArray.forEach { gid -> EhDB.updateHistoryFavSlot(gid, slot) }
        }
    }

    private class FavDrawerHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val key: TextView = itemView.findViewById(R.id.key)
        val value: TextView = itemView.findViewById(R.id.value)
    }

    private inner class AddFavoritesListener(
        context: Context,
        private val taskId: Int,
        private val keyword: String?,
        private val backup: List<GalleryInfo>,
        private val gidArray: LongArray?,
        private val slot: Int,
    ) : EhCallback<FavoritesScene?, Void?>(context) {
        override fun onSuccess(result: Void?) {
            updateHistoryFavSlot(gidArray, slot)
            onGetFavoritesLocal(keyword, taskId)
        }

        override fun onFailure(e: Exception) {
            lifecycleScope.launchIO {
                EhDB.putLocalFavorites(backup)
                withUIContext { onGetFavoritesLocal(keyword, taskId) }
            }
        }

        override fun onCancel() {}
    }

    private inner class GetFavoritesListener(
        context: Context,
        private val taskId: Int,
        // Local fav is shown now, but operation need be done for cloud fav
        private val local: Boolean,
        private val keyword: String?,
        private val gidArray: LongArray?,
        private val slot: Int,
    ) : EhCallback<FavoritesScene?, FavoritesParser.Result>(context) {
        override fun onSuccess(result: FavoritesParser.Result) {
            Settings.favCat = result.catArray
            Settings.favCount = result.countArray
            updateHistoryFavSlot(gidArray, slot)
            if (local) {
                onGetFavoritesLocal(keyword, taskId)
            } else {
                onGetFavoritesSuccess(result, taskId)
            }
        }

        override fun onFailure(e: Exception) {
            if (local) {
                Log.e("FavoritesScene", "Error", e)
                onGetFavoritesLocal(keyword, taskId)
            } else {
                onGetFavoritesFailure(e, taskId)
            }
        }

        override fun onCancel() {}
    }

    private inner class FavDrawerAdapter(private val inflater: LayoutInflater) : RecyclerView.Adapter<FavDrawerHolder>() {
        override fun getItemViewType(position: Int): Int = position

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): FavDrawerHolder = FavDrawerHolder(inflater.inflate(R.layout.item_drawer_favorites, parent, false))

        @SuppressLint("SetTextI18n")
        override fun onBindViewHolder(holder: FavDrawerHolder, position: Int) {
            when (position) {
                0 -> {
                    holder.key.setText(R.string.local_favorites)
                    holder.value.text = favLocalCount.toString()
                    holder.itemView.isEnabled = true
                }
                1 -> {
                    holder.key.setText(R.string.cloud_favorites)
                    holder.value.text = favCountSum.toString()
                    holder.itemView.isEnabled = true
                }
                else -> {
                    val cats = favCatArray ?: return
                    val counts = favCountArray ?: return
                    if (cats.size < position - 1 || counts.size < position - 1) return
                    holder.key.text = cats[position - 2]
                    holder.value.text = counts[position - 2].toString()
                    holder.itemView.isEnabled = true
                }
            }
            holder.itemView.setOnClickListener { onItemClick(holder.itemView, position) }
        }

        override fun getItemCount(): Int = if (favCatArray == null) 2 else 12
    }

    private inner class FavoritesAdapter(
        inflater: LayoutInflater,
        resources: Resources,
        recyclerView: RecyclerView,
        type: Int,
    ) : GalleryAdapter(inflater, resources, recyclerView, type, false) {
        override fun getItemCount(): Int = helper?.size ?: 0

        override fun onItemClick(view: View, position: Int) {
            this@FavoritesScene.onItemClick(view, position)
        }

        // A long click is always consumed
        override fun onItemLongClick(view: View, position: Int): Boolean {
            this@FavoritesScene.onItemLongClick(position)
            return true
        }

        override fun getDataAt(position: Int): GalleryInfo? = helper?.dataAt(position)
    }

    private inner class FavoritesHelper : GalleryInfoContentHelper() {
        override fun getPageData(
            taskId: Int,
            type: Int,
            page: Int,
            index: String?,
            isNext: Boolean,
        ) {
            mainActivity ?: return
            if (enableModify) {
                enableModify = false
                val local = urlBuilder.favCat == FavListUrlBuilder.FAV_CAT_LOCAL
                val gidArray = modifyGiList.map { it.gid }.toLongArray()
                if (modifyAdd) {
                    val tokenArray = modifyGiList.map { it.token }.toTypedArray()
                    val modifyGiListBackup = modifyGiList.toList()
                    modifyGiList.clear()
                    EhRequest().apply {
                        setMethod(EhClient.METHOD_ADD_FAVORITES_RANGE)
                        setCallback(
                            AddFavoritesListener(context, taskId, urlBuilder.keyword, modifyGiListBackup, gidArray, favSlot),
                        )
                        setArgs(gidArray, tokenArray, modifyFavCat)
                    }.enqueue(this@FavoritesScene)
                } else {
                    modifyGiList.clear()
                    val url = if (local) EhUrl.favoritesUrl else urlBuilder.build()
                    urlBuilder.setIndex(index, true)
                    EhRequest().apply {
                        setMethod(EhClient.METHOD_MODIFY_FAVORITES)
                        setCallback(
                            GetFavoritesListener(context, taskId, local, urlBuilder.keyword, gidArray, favSlot),
                        )
                        setArgs(url, gidArray, modifyFavCat)
                    }.enqueue(this@FavoritesScene)
                }
            } else if (urlBuilder.favCat == FavListUrlBuilder.FAV_CAT_LOCAL) {
                val keyword = urlBuilder.keyword
                lifecycleScope.launch { onGetFavoritesLocal(keyword, taskId) }
            } else {
                urlBuilder.setIndex(index, isNext)
                urlBuilder.jumpTo = jumpTo
                val url = urlBuilder.build()
                EhRequest().apply {
                    setMethod(EhClient.METHOD_GET_FAVORITES)
                    setCallback(
                        GetFavoritesListener(context, taskId, false, urlBuilder.keyword, null, -2),
                    )
                    setArgs(url)
                }.enqueue(this@FavoritesScene)
            }
        }

        override val context
            get() = this@FavoritesScene.requireContext()

        override fun notifyDataSetChanged() {
            recyclerView?.outOfCustomChoiceMode()
            adapter?.notifyDataSetChanged()
        }

        override fun notifyItemRangeInserted(positionStart: Int, itemCount: Int) {
            adapter?.notifyItemRangeInserted(positionStart, itemCount)
        }

        override fun onShowView(hiddenView: View, shownView: View) {
            searchBarMover?.showSearchBar()
        }

        override fun isDuplicate(d1: GalleryInfo?, d2: GalleryInfo?): Boolean = d1 != null && d2 != null && d1.gid == d2.gid

        override fun onScrollToPosition(position: Int) {
            if (position == 0) {
                searchBarMover?.showSearchBar()
            }
        }
    }

    companion object {
        private const val ANIMATE_TIME = 300L
        private const val KEY_URL_BUILDER = "url_builder"
        private const val KEY_SEARCH_MODE = "search_mode"
        private const val KEY_HAS_FIRST_REFRESH = "has_first_refresh"
        private const val KEY_FAV_COUNT_ARRAY = "fav_count_array"
    }
}
