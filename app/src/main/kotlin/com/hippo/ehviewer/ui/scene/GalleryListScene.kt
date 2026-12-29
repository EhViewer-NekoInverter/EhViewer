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

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.annotation.SuppressLint
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.content.res.Resources
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.ImageSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewPropertyAnimator
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly
import androidx.annotation.IntDef
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.PopupMenu
import androidx.appcompat.widget.Toolbar
import androidx.core.view.GravityCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsAnimationCompat
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.drawerlayout.widget.DrawerLayout
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.datepicker.CalendarConstraints
import com.google.android.material.datepicker.CompositeDateValidator
import com.google.android.material.datepicker.DateValidatorPointBackward
import com.google.android.material.datepicker.DateValidatorPointForward
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.hippo.app.EditTextCheckBoxDialogBuilder
import com.hippo.app.EditTextDialogBuilder
import com.hippo.drawable.AddDeleteDrawable
import com.hippo.drawable.DrawerArrowDrawable
import com.hippo.easyrecyclerview.EasyRecyclerView
import com.hippo.easyrecyclerview.FastScroller.OnDragHandlerListener
import com.hippo.easyrecyclerview.LinearDividerItemDecoration
import com.hippo.ehviewer.EhApplication.Companion.favouriteStatusRouter
import com.hippo.ehviewer.EhDB
import com.hippo.ehviewer.FavouriteStatusRouter
import com.hippo.ehviewer.R
import com.hippo.ehviewer.Settings
import com.hippo.ehviewer.WindowInsetsAnimationHelper
import com.hippo.ehviewer.client.EhClient
import com.hippo.ehviewer.client.EhRequest
import com.hippo.ehviewer.client.EhUtils
import com.hippo.ehviewer.client.data.GalleryInfo
import com.hippo.ehviewer.client.data.ListUrlBuilder
import com.hippo.ehviewer.client.data.ListUrlBuilder.Companion.MODE_SUBSCRIPTION
import com.hippo.ehviewer.client.data.ListUrlBuilder.Companion.MODE_TOPLIST
import com.hippo.ehviewer.client.data.ListUrlBuilder.Companion.MODE_WHATS_HOT
import com.hippo.ehviewer.client.exception.EhException
import com.hippo.ehviewer.client.parser.GalleryDetailUrlParser
import com.hippo.ehviewer.client.parser.GalleryListParser
import com.hippo.ehviewer.client.parser.GalleryPageUrlParser
import com.hippo.ehviewer.dao.DownloadInfo
import com.hippo.ehviewer.dao.QuickSearch
import com.hippo.ehviewer.download.DownloadManager
import com.hippo.ehviewer.download.DownloadManager.DownloadInfoListener
import com.hippo.ehviewer.ui.CommonOperations
import com.hippo.ehviewer.ui.GalleryActivity
import com.hippo.ehviewer.ui.dialog.SelectItemWithIconAdapter
import com.hippo.ehviewer.widget.GalleryInfoContentHelper
import com.hippo.ehviewer.widget.SearchBar
import com.hippo.ehviewer.widget.SearchBar.OnStateChangeListener
import com.hippo.ehviewer.widget.SearchBar.Suggestion
import com.hippo.ehviewer.widget.SearchBar.SuggestionProvider
import com.hippo.ehviewer.widget.SearchLayout
import com.hippo.scene.Announcer
import com.hippo.scene.SceneFragment
import com.hippo.util.getParcelableCompat
import com.hippo.util.launchIO
import com.hippo.util.toEpochMillis
import com.hippo.util.withUIContext
import com.hippo.view.BringOutTransition
import com.hippo.view.ViewTransition
import com.hippo.widget.ContentLayout
import com.hippo.widget.FabLayout
import com.hippo.widget.FabLayout.OnClickFabListener
import com.hippo.widget.FabLayout.OnExpandListener
import com.hippo.widget.SearchBarMover
import com.hippo.yorozuya.AnimationUtils
import com.hippo.yorozuya.LayoutUtils
import com.hippo.yorozuya.MathUtils
import kotlin.time.Clock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.todayIn
import rikka.core.res.resolveColor

class GalleryListScene :
    BaseScene(),
    OnDragHandlerListener,
    OnStateChangeListener,
    SearchLayout.Helper,
    SearchBarMover.Helper,
    SearchBar.Helper,
    OnClickFabListener,
    OnExpandListener {
    @SuppressLint("NotifyDataSetChanged")
    private val downloadInfoListener = object : DownloadInfoListener {
        override fun onAdd(info: DownloadInfo, list: List<DownloadInfo>, position: Int) {
            adapter?.notifyDataSetChanged()
        }
        override fun onUpdate(info: DownloadInfo, list: List<DownloadInfo>) {}
        override fun onUpdateAll() {}
        override fun onReload() {
            adapter?.notifyDataSetChanged()
        }
        override fun onChange() {
            adapter?.notifyDataSetChanged()
        }
        override fun onRenameLabel(from: String, to: String) {}
        override fun onRemove(info: DownloadInfo, list: List<DownloadInfo>, position: Int) {
            adapter?.notifyDataSetChanged()
        }
        override fun onUpdateLabels() {}
    }

    @SuppressLint("NotifyDataSetChanged")
    private val favouriteStatusRouterListener = FavouriteStatusRouter.Listener { _, _ ->
        adapter?.notifyDataSetChanged()
    }

    private val onScrollListener = object : RecyclerView.OnScrollListener() {
        override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {}
        override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
            if (dy >= hideActionFabSlop) {
                hideActionFab()
            } else if (dy <= -hideActionFabSlop / 2) {
                showActionFab()
            }
        }
    }

    private val actionFabAnimatorListener = object : AnimatorListenerAdapter() {
        override fun onAnimationEnd(animation: Animator) {
            fabLayout?.primaryFab?.visibility = View.INVISIBLE
        }
    }

    private val searchFabAnimatorListener = object : AnimatorListenerAdapter() {
        override fun onAnimationEnd(animation: Animator) {
            searchFab?.visibility = View.INVISIBLE
        }
    }

    private val selectImageLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { result: Uri? -> searchLayout?.setImageUri(result) }

    private lateinit var urlBuilder: ListUrlBuilder
    private lateinit var quickSearchList: MutableList<QuickSearch>
    private var recyclerView: EasyRecyclerView? = null
    private var adapter: GalleryListAdapter? = null
    private var helper: GalleryListHelper? = null
    private var viewTransition: ViewTransition? = null
    private var searchBar: SearchBar? = null
    private var searchBarMover: SearchBarMover? = null
    private var searchFab: View? = null
    private var searchLayout: SearchLayout? = null
    private var leftDrawable: DrawerArrowDrawable? = null
    private var rightDrawable: AddDeleteDrawable? = null
    private var fabAnimator: ViewPropertyAnimator? = null
    private var actionFabDrawable: AddDeleteDrawable? = null
    private var fabLayout: FabLayout? = null
    private var hideActionFabSlop = 0
    private var showActionFab = true
    private var drawerViewTransition: ViewTransition? = null
    private var itemTouchHelper: ItemTouchHelper? = null

    @State
    private var state = STATE_NORMAL

    // Double click to exit
    private var pressBackTime: Long = 0
    private var navCheckedId = 0
    private var hasFirstRefresh = false
    private var isTopList = false

    override fun getNavCheckedItem(): Int = navCheckedId

    private fun handleArgs(args: Bundle?) {
        args ?: return
        urlBuilder = when (args.getString(KEY_ACTION)) {
            ACTION_HOMEPAGE -> ListUrlBuilder()
            ACTION_SUBSCRIPTION -> ListUrlBuilder(MODE_SUBSCRIPTION)
            ACTION_WHATS_HOT -> ListUrlBuilder(MODE_WHATS_HOT)
            ACTION_TOP_LIST -> ListUrlBuilder(MODE_TOPLIST, searchKeyword = Settings.defaultTopList)
            ACTION_LIST_URL_BUILDER -> args.getParcelableCompat<ListUrlBuilder>(KEY_LIST_URL_BUILDER)
                ?.copy() ?: ListUrlBuilder()
            else -> throw IllegalStateException("Wrong KEY_ACTION:${args.getString(KEY_ACTION)} when handle args!")
        }
    }

    override fun onNewArguments(args: Bundle) {
        handleArgs(args)
        onUpdateUrlBuilder()
        helper?.refresh()
        setState(STATE_NORMAL)
        searchBarMover?.showSearchBar()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DownloadManager.addDownloadInfoListener(downloadInfoListener)
        favouriteStatusRouter.addListener(favouriteStatusRouterListener)
        if (savedInstanceState == null) {
            handleArgs(arguments)
        } else {
            onRestore(savedInstanceState)
        }
    }

    override fun onResume() {
        super.onResume()
        adapter?.type = Settings.listMode
    }

    private fun onRestore(savedInstanceState: Bundle) {
        hasFirstRefresh = savedInstanceState.getBoolean(KEY_HAS_FIRST_REFRESH)
        urlBuilder = savedInstanceState.getParcelableCompat(KEY_LIST_URL_BUILDER) ?: ListUrlBuilder()
        state = savedInstanceState.getInt(KEY_STATE)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        val shouldRefreshAgain = helper?.shownViewIndex == 1
        outState.putBoolean(KEY_HAS_FIRST_REFRESH, if (shouldRefreshAgain) false else hasFirstRefresh)
        outState.putParcelable(KEY_LIST_URL_BUILDER, urlBuilder)
        outState.putInt(KEY_STATE, state)
    }

    override fun onDestroy() {
        super.onDestroy()
        DownloadManager.removeDownloadInfoListener(downloadInfoListener)
        favouriteStatusRouter.removeListener(favouriteStatusRouterListener)
    }

    private fun setSearchBarHint(bar: SearchBar) {
        bar.setEditTextHint(getString(if (EhUtils.isExHentai) R.string.gallery_list_search_bar_hint_exhentai else R.string.gallery_list_search_bar_hint_e_hentai))
    }

    private fun setSearchBarSuggestionProvider(bar: SearchBar) {
        bar.setSuggestionProvider(object : SuggestionProvider {
            override fun providerSuggestions(text: String): List<Suggestion>? {
                GalleryDetailUrlParser.parse(text, false)?.let {
                    return listOf(GalleryDetailUrlSuggestion(it.gid, it.token))
                }
                GalleryPageUrlParser.parse(text, false)?.let {
                    return listOf(GalleryPageUrlSuggestion(it.gid, it.pToken, it.page))
                }
                return null
            }
        })
    }

    private fun wrapTagKeyword(keyword: String): String = when {
        keyword.endsWith(':') -> keyword
        keyword.contains(' ') -> {
            val tag = keyword.substringAfter(':')
            val prefix = keyword.dropLast(tag.length)
            "$prefix\"$tag$\""
        }
        else -> "$keyword$"
    }

    // Update search bar title, drawer checked item
    private fun onUpdateUrlBuilder() {
        val resources = resourcesOrNull ?: return
        val layout = searchLayout ?: return
        val fab = fabLayout ?: return

        var keyword = urlBuilder.keyword
        val category = urlBuilder.category
        val mode = urlBuilder.mode
        val isPopular = mode == MODE_WHATS_HOT
        val topList = mode == MODE_TOPLIST

        if (topList != isTopList) {
            isTopList = topList
            recreateDrawerView()
            fab.secondaryFabAt(0)?.setImageResource(
                if (topList) R.drawable.ic_baseline_format_list_numbered_24 else R.drawable.v_magnify_x24,
            )
        }

        fab.setSecondaryFabVisibilityAt(1, !isPopular)
        fab.setSecondaryFabVisibilityAt(2, !topList && !isPopular)
        layout.setNormalSearchMode(if (mode == MODE_SUBSCRIPTION) R.id.search_subscription_search else R.id.search_normal_search)

        if (!keyword.isNullOrEmpty() && searchBar != null && !isTopList) {
            if (mode == ListUrlBuilder.MODE_TAG) {
                keyword = wrapTagKeyword(keyword)
            }
            searchBar?.setText(keyword)
            searchBar?.cursorToEnd()
        }

        val title = getSuitableTitleForUrlBuilder(resources, urlBuilder, true) ?: resources.getString(R.string.search)
        searchBar?.setTitle(title)

        val checkedItemId = when (mode) {
            ListUrlBuilder.MODE_NORMAL -> if (EhUtils.NONE == category && keyword.isNullOrEmpty()) R.id.nav_homepage else 0
            MODE_SUBSCRIPTION -> R.id.nav_subscription
            MODE_WHATS_HOT -> R.id.nav_whats_hot
            MODE_TOPLIST -> R.id.nav_toplist
            ListUrlBuilder.MODE_TAG, ListUrlBuilder.MODE_UPLOADER, ListUrlBuilder.MODE_IMAGE_SEARCH -> 0
            else -> throw IllegalStateException("Unexpected value: $mode")
        }
        setNavCheckedItem(checkedItemId)
        navCheckedId = checkedItemId
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val view = inflater.inflate(R.layout.scene_gallery_list, container, false)
        val context = requireContext()
        hideActionFabSlop = ViewConfiguration.get(context).scaledTouchSlop
        showActionFab = true
        val mainLayout = view.findViewById<View>(R.id.main_layout)
        val contentLayout = mainLayout.findViewById<ContentLayout>(R.id.content_layout)
        val rv = contentLayout.recyclerView.also { recyclerView = it }
        val fastScroller = contentLayout.fastScroller
        val layout = mainLayout.findViewById<SearchLayout>(R.id.search_layout).also { searchLayout = it }
        val bar = mainLayout.findViewById<SearchBar>(R.id.search_bar).also { searchBar = it }
        val fab = mainLayout.findViewById<FabLayout>(R.id.fab_layout).also { fabLayout = it }
        val sFab = mainLayout.findViewById<View>(R.id.search_fab).also { searchFab = it }

        ViewCompat.setWindowInsetsAnimationCallback(
            view,
            WindowInsetsAnimationHelper(
                WindowInsetsAnimationCompat.Callback.DISPATCH_MODE_STOP,
                fab,
                sFab.parent as View,
            ),
        )
        val paddingTopSB = resources.getDimensionPixelOffset(R.dimen.gallery_padding_top_search_bar)
        val paddingBottomFab = resources.getDimensionPixelOffset(R.dimen.gallery_padding_bottom_fab)
        viewTransition = BringOutTransition(contentLayout, layout)
        val listHelper = GalleryListHelper().also { helper = it }
        contentLayout.apply {
            setHelper(listHelper)
            fastScroller.setOnDragHandlerListener(this@GalleryListScene)
            setFitPaddingTop(paddingTopSB)
        }
        adapter = GalleryListAdapter(inflater, resources, rv, Settings.listMode)
        rv.apply {
            clipToPadding = false
            clipChildren = false
            addOnScrollListener(onScrollListener)
        }
        fastScroller.setPadding(
            fastScroller.paddingLeft,
            fastScroller.paddingTop + paddingTopSB,
            fastScroller.paddingRight,
            fastScroller.paddingBottom,
        )
        val arrow = DrawerArrowDrawable(context, theme.resolveColor(android.R.attr.colorControlNormal))
        val addDelete = AddDeleteDrawable(context, theme.resolveColor(android.R.attr.colorControlNormal))
        leftDrawable = arrow
        rightDrawable = addDelete
        bar.apply {
            setLeftDrawable(arrow)
            setRightDrawable(addDelete)
            setHelper(this@GalleryListScene)
            setOnStateChangeListener(this@GalleryListScene)
            setSearchBarHint(this)
            setSearchBarSuggestionProvider(this)
        }
        layout.apply {
            setHelper(this@GalleryListScene)
            setPadding(paddingLeft, paddingTop + paddingTopSB, paddingRight, paddingBottom + paddingBottomFab)
        }
        val fabDrawable = AddDeleteDrawable(context, context.getColor(R.color.primary_drawable_dark))
        actionFabDrawable = fabDrawable
        fab.apply {
            setAutoCancel(true)
            isExpanded = false
            setHidePrimaryFab(false)
            setOnClickFabListener(this@GalleryListScene)
            setOnExpandListener(this@GalleryListScene)
            primaryFab?.setImageDrawable(fabDrawable)
        }
        addAboveSnackView(fab)
        sFab.setOnClickListener {
            if (state != STATE_NORMAL) {
                searchBar?.applySearch()
                hideSoftInput()
            }
        }
        searchBarMover = SearchBarMover(this, bar, rv, layout)

        onUpdateUrlBuilder()

        val newState = state
        state = STATE_NORMAL
        setState(newState, false)

        if (!hasFirstRefresh) {
            hasFirstRefresh = true
            listHelper.firstRefresh()
        }
        return view
    }

    override fun onDestroyView() {
        super.onDestroyView()
        searchBarMover?.cancelAnimation()
        searchBarMover = null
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
        searchLayout = null
        searchBar = null
        searchFab = null
        viewTransition = null
        leftDrawable = null
        rightDrawable = null
        actionFabDrawable = null
    }

    private fun updateDrawerView(animation: Boolean) {
        drawerViewTransition?.showView(if (isTopList || quickSearchList.isNotEmpty()) 0 else 1, animation)
    }

    private fun showQuickSearchTipDialog() {
        val context = context ?: return
        AlertDialog.Builder(context)
            .setTitle(R.string.readme)
            .setMessage(R.string.add_quick_search_tip)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun showAddQuickSearchDialog(qsAdapter: QsDrawerAdapter) {
        val context = context ?: return
        val currentHelper = helper ?: return

        // Can't add image search as quick search
        if (urlBuilder.mode == ListUrlBuilder.MODE_IMAGE_SEARCH) {
            showTip(R.string.image_search_not_quick_search, LENGTH_LONG)
            return
        }

        val gi = currentHelper.firstVisibleItem
        val next = gi?.let { "@${it.gid + 1}" }

        for (q in quickSearchList) {
            if (urlBuilder.equalsQuickSearch(q)) {
                val qName = q.name ?: continue
                val i = qName.lastIndexOf('@')
                if (i != -1 && qName.substring(i) == next) {
                    showTip(getString(R.string.duplicate_quick_search, qName), LENGTH_LONG)
                    return
                }
            }
        }

        val builder = EditTextCheckBoxDialogBuilder(
            context,
            getSuitableTitleForUrlBuilder(context.resources, urlBuilder, false),
            getString(R.string.quick_search),
            getString(R.string.save_progress),
            Settings.qSSaveProgress,
        ).apply {
            setTitle(R.string.add_quick_search_dialog_title)
            setPositiveButton(android.R.string.ok, null)
        }
        val dialog = builder.show()
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            lifecycleScope.launchIO {
                var text = builder.text.trim()
                if (text.isEmpty()) {
                    withUIContext { builder.setError(getString(R.string.name_is_empty)) }
                    return@launchIO
                }

                val checked = builder.isChecked
                Settings.putQSSaveProgress(checked)
                if (checked && next != null) {
                    text += next
                }

                if (quickSearchList.any { it.name == text }) {
                    withUIContext { builder.setError(getString(R.string.duplicate_name)) }
                    return@launchIO
                }
                withUIContext { builder.setError(null) }
                dialog.dismiss()
                val quickSearch = urlBuilder.toQuickSearch().apply { name = text }
                quickSearchList.add(quickSearch)
                EhDB.insertQuickSearch(quickSearch)
                withUIContext {
                    qsAdapter.notifyItemInserted(quickSearchList.size - 1)
                    updateDrawerView(true)
                }
            }
        }
    }

    override fun onCreateDrawerView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val view = inflater.inflate(R.layout.drawer_list_rv, container, false)
        val toolbar = view.findViewById<Toolbar>(R.id.toolbar)
        val tip = view.findViewById<TextView>(R.id.tip)
        val drawerRv = view.findViewById<EasyRecyclerView>(R.id.recycler_view_drawer)
        drawerViewTransition = ViewTransition(drawerRv, tip)
        drawerRv.apply {
            layoutManager = LinearLayoutManager(requireContext())
            addItemDecoration(
                LinearDividerItemDecoration(
                    LinearDividerItemDecoration.VERTICAL,
                    theme.resolveColor(R.attr.dividerColor),
                    LayoutUtils.dpToPx(requireContext(), 1f),
                ).apply { setShowLastDivider(true) },
            )
        }
        val qsDrawerAdapter = QsDrawerAdapter(inflater).apply { setHasStableIds(true) }
        itemTouchHelper = ItemTouchHelper(GalleryListQSItemTouchHelperCallback(qsDrawerAdapter)).also {
            it.attachToRecyclerView(drawerRv)
        }
        lifecycleScope.launchIO {
            quickSearchList = EhDB.getAllQuickSearch().toMutableList()
            withUIContext {
                drawerRv.adapter = qsDrawerAdapter
                updateDrawerView(false)
            }
        }
        tip.setText(R.string.quick_search_tip)
        toolbar.setTitle(if (isTopList) R.string.toplist else R.string.quick_search)
        if (!isTopList) toolbar.inflateMenu(R.menu.drawer_gallery_list)
        toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_add -> showAddQuickSearchDialog(qsDrawerAdapter)
                R.id.action_help -> showQuickSearchTipDialog()
            }
            true
        }
        return view
    }

    private fun checkDoubleClickExit(): Boolean {
        if (stackIndex != 0) return false
        val time = System.currentTimeMillis()
        return if (time - pressBackTime > BACK_PRESSED_INTERVAL) {
            pressBackTime = time
            showTip(R.string.press_twice_exit, LENGTH_SHORT)
            true
        } else {
            false
        }
    }

    override fun onBackPressed() {
        val fab = fabLayout
        if (fab != null && fab.isExpanded) {
            fab.setExpanded(expanded = false, animation = true)
            return
        }
        val handled = when (state) {
            STATE_NORMAL -> checkDoubleClickExit()
            STATE_SIMPLE_SEARCH, STATE_SEARCH -> {
                setState(STATE_NORMAL)
                true
            }
            STATE_SEARCH_SHOW_LIST -> {
                setState(STATE_SEARCH)
                true
            }
            else -> false
        }
        if (!handled) {
            finish()
        }
    }

    fun onItemClick(view: View, position: Int) {
        if (recyclerView == null) return
        val gi = helper?.dataAt(position) ?: return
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

    override fun onClickPrimaryFab(view: FabLayout, fab: FloatingActionButton) {
        if (state == STATE_NORMAL) {
            view.toggle()
        }
    }

    private fun showGoToDialog() {
        val context = context ?: return
        val currentHelper = helper ?: return
        if (isTopList) {
            val page = currentHelper.pageForTop + 1
            val pages = currentHelper.pages
            val hint = getString(R.string.go_to_hint, page, pages)
            val builder = EditTextDialogBuilder(context, null, hint).apply {
                editText.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            }
            val dialog = builder.setTitle(R.string.go_to)
                .setPositiveButton(android.R.string.ok, null)
                .show()
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                val goTo = builder.text.trim().toIntOrNull()?.minus(1)
                if (goTo == null) {
                    builder.setError(getString(R.string.error_invalid_number))
                    return@setOnClickListener
                }
                if (goTo !in 0 until pages) {
                    builder.setError(getString(R.string.error_out_of_range))
                    return@setOnClickListener
                }
                builder.setError(null)
                currentHelper.goTo(goTo)
                dialog.dismiss()
            }
        } else {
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
                    currentHelper.goTo(v, true)
                }
            }
        }
    }

    private fun showGidDialog() {
        val context = context ?: return
        val currentHelper = helper ?: return
        val builder = EditTextDialogBuilder(context, null, getString(R.string.go_to_gid))
        val dialog = builder.setTitle(R.string.go_to)
            .setPositiveButton(android.R.string.ok, null)
            .show()
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            val text = builder.text.trim().ifEmpty { "0" }
            val goTo = text.toIntOrNull()?.plus(1)
            if (goTo == null) {
                builder.setError(getString(R.string.error_invalid_number))
                return@setOnClickListener
            }
            if (goTo < 1) {
                builder.setError(getString(R.string.error_out_of_range))
                return@setOnClickListener
            }
            builder.setError(null)
            currentHelper.goTo(goTo.toString(), goTo != 1)
            dialog.dismiss()
        }
    }

    override fun onClickSecondaryFab(view: FabLayout, fab: FloatingActionButton, position: Int) {
        val currentHelper = helper ?: return
        when (position) {
            0 -> openDrawer(GravityCompat.END)
            1 -> if (!isTopList || currentHelper.canGoTo()) showGoToDialog()
            2 -> showGidDialog()
            3 -> currentHelper.refresh()
        }
        view.isExpanded = false
    }

    override fun onExpand(expanded: Boolean) {
        val drawable = actionFabDrawable ?: return
        if (expanded) {
            setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED, GravityCompat.START)
            setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED, GravityCompat.END)
            drawable.setDelete(ANIMATE_TIME)
        } else {
            setDrawerLockMode(DrawerLayout.LOCK_MODE_UNLOCKED, GravityCompat.START)
            setDrawerLockMode(DrawerLayout.LOCK_MODE_UNLOCKED, GravityCompat.END)
            drawable.setAdd(ANIMATE_TIME)
        }
    }

    fun onItemLongClick(position: Int): Boolean {
        val context = context ?: return false
        val activity = mainActivity ?: return false
        val gi = helper?.dataAt(position) ?: return true
        val downloaded = DownloadManager.getDownloadState(gi.gid) != DownloadInfo.STATE_INVALID
        val favourited = gi.favoriteSlot != -2
        val items = buildList<CharSequence> {
            add(context.getString(R.string.read))
            add(context.getString(if (downloaded) R.string.delete_downloads else R.string.download))
            add(context.getString(if (favourited) R.string.remove_from_favourites else R.string.add_to_favourites))
            if (downloaded) add(context.getString(R.string.download_move_dialog_title))
        }.toTypedArray()
        val icons = buildList {
            add(R.drawable.v_book_open_x24)
            add(if (downloaded) R.drawable.v_delete_x24 else R.drawable.v_download_x24)
            add(if (favourited) R.drawable.v_heart_broken_x24 else R.drawable.v_heart_x24)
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
                    3 -> {
                        val labels = buildList {
                            add(getString(R.string.default_download_label_name))
                            addAll(DownloadManager.labelList.mapNotNull { it.label })
                        }.toTypedArray()
                        AlertDialog.Builder(context)
                            .setTitle(R.string.download_move_dialog_title)
                            .setItems(labels) { _, selected ->
                                this@GalleryListScene.context ?: return@setItems
                                recyclerView?.outOfCustomChoiceMode()
                                val downloadInfo = DownloadManager.getDownloadInfo(gi.gid) ?: return@setItems
                                val targetLabel = if (selected == 0) null else labels[selected]
                                DownloadManager.changeLabel(listOf(downloadInfo), targetLabel)
                            }
                            .show()
                    }
                }
            }.show()
        return true
    }

    private fun showActionFab() {
        val fab: View = fabLayout?.primaryFab ?: return
        if (state == STATE_NORMAL && !showActionFab) {
            showActionFab = true
            fabAnimator?.cancel()
            fab.isVisible = true
            fab.rotation = -45.0f
            fabAnimator = fab.animate().scaleX(1.0f).scaleY(1.0f).rotation(0.0f).setListener(null)
                .setDuration(ANIMATE_TIME).setStartDelay(0L)
                .setInterpolator(AnimationUtils.fastSlowInterpolator)
                .also(ViewPropertyAnimator::start)
        }
    }

    private fun hideActionFab() {
        val fab: View = fabLayout?.primaryFab ?: return
        if (state == STATE_NORMAL && showActionFab) {
            showActionFab = false
            fabAnimator?.cancel()
            fabAnimator = fab.animate().scaleX(0.0f).scaleY(0.0f).setListener(actionFabAnimatorListener)
                .setDuration(ANIMATE_TIME).setStartDelay(0L)
                .setInterpolator(AnimationUtils.slowFastInterpolator)
                .also(ViewPropertyAnimator::start)
        }
    }

    private fun selectSearchFab(animation: Boolean) {
        val layout = fabLayout ?: return
        val sFab = searchFab ?: return
        val fab: View = layout.primaryFab ?: return
        showActionFab = false
        if (animation) {
            val delay = if (fab.isInvisible) {
                0L
            } else {
                layout.setExpanded(expanded = false, animation = true)
                fab.animate().scaleX(0.0f).scaleY(0.0f).setListener(actionFabAnimatorListener)
                    .setDuration(ANIMATE_TIME).setStartDelay(0L)
                    .setInterpolator(AnimationUtils.slowFastInterpolator).start()
                ANIMATE_TIME
            }
            sFab.isVisible = true
            sFab.rotation = -45.0f
            sFab.animate().scaleX(1.0f).scaleY(1.0f).rotation(0.0f).setListener(null)
                .setDuration(ANIMATE_TIME).setStartDelay(delay)
                .setInterpolator(AnimationUtils.fastSlowInterpolator).start()
        } else {
            layout.setExpanded(expanded = false, animation = false)
            fab.visibility = View.INVISIBLE
            fab.scaleX = 0.0f
            fab.scaleY = 0.0f
            sFab.isVisible = true
            sFab.scaleX = 1.0f
            sFab.scaleY = 1.0f
        }
    }

    private fun selectActionFab(animation: Boolean) {
        val layout = fabLayout ?: return
        val sFab = searchFab ?: return
        val fab: View = layout.primaryFab ?: return
        showActionFab = true
        if (animation) {
            val delay = if (sFab.isInvisible) {
                0L
            } else {
                sFab.animate().scaleX(0.0f).scaleY(0.0f)
                    .setListener(searchFabAnimatorListener)
                    .setDuration(ANIMATE_TIME).setStartDelay(0L)
                    .setInterpolator(AnimationUtils.slowFastInterpolator).start()
                ANIMATE_TIME
            }
            fab.isVisible = true
            fab.rotation = -45.0f
            fab.animate().scaleX(1.0f).scaleY(1.0f).rotation(0.0f).setListener(null)
                .setDuration(ANIMATE_TIME).setStartDelay(delay)
                .setInterpolator(AnimationUtils.fastSlowInterpolator).start()
        } else {
            layout.setExpanded(expanded = false, animation = false)
            fab.isVisible = true
            fab.scaleX = 1.0f
            fab.scaleY = 1.0f
            sFab.visibility = View.INVISIBLE
            sFab.scaleX = 0.0f
            sFab.scaleY = 0.0f
        }
    }

    private fun setState(@State newState: Int, animation: Boolean = true) {
        val bar = searchBar ?: return
        val mover = searchBarMover ?: return
        val transition = viewTransition ?: return
        val layout = searchLayout ?: return
        if (state == newState) return
        val oldState = state
        state = newState

        val wasShowingSearch = oldState == STATE_SEARCH || oldState == STATE_SEARCH_SHOW_LIST
        val nowShowingSearch = newState == STATE_SEARCH || newState == STATE_SEARCH_SHOW_LIST
        if (wasShowingSearch != nowShowingSearch) {
            transition.showView(if (nowShowingSearch) 1 else 0, animation)
        }
        if (!wasShowingSearch && nowShowingSearch) {
            layout.scrollSearchContainerToTop()
        }
        val barState = when (newState) {
            STATE_NORMAL -> SearchBar.STATE_NORMAL
            STATE_SEARCH -> SearchBar.STATE_SEARCH
            else -> SearchBar.STATE_SEARCH_LIST
        }
        bar.setState(barState, animation)
        mover.returnSearchBarPosition()
        if (oldState == STATE_NORMAL) {
            selectSearchFab(animation)
        } else if (newState == STATE_NORMAL) {
            selectActionFab(animation)
        }
    }

    override fun onClickTitle() {
        if (state == STATE_NORMAL) {
            setState(STATE_SIMPLE_SEARCH)
        }
    }

    override fun onClickLeftIcon() {
        val bar = searchBar ?: return
        if (bar.getState() == SearchBar.STATE_NORMAL) {
            toggleDrawer(GravityCompat.START)
        } else {
            setState(STATE_NORMAL)
        }
    }

    override fun onClickRightIcon() {
        val bar = searchBar ?: return
        if (bar.getState() == SearchBar.STATE_NORMAL) {
            setState(STATE_SEARCH)
        } else if (bar.getEditText().length() == 0) {
            setState(STATE_NORMAL)
        } else {
            bar.setText("")
        }
    }

    override fun onSearchEditTextClick() {
        if (state == STATE_SEARCH) {
            setState(STATE_SEARCH_SHOW_LIST)
        }
    }

    override fun onApplySearch(query: String) {
        val currentHelper = helper ?: return
        val layout = searchLayout ?: return
        if (state == STATE_SEARCH || state == STATE_SEARCH_SHOW_LIST) {
            try {
                layout.formatListUrlBuilder(urlBuilder, query)
            } catch (e: EhException) {
                showTip(e.message, LENGTH_LONG)
                return
            }
        } else {
            val newMode = if (urlBuilder.mode == MODE_SUBSCRIPTION) MODE_SUBSCRIPTION else ListUrlBuilder.MODE_NORMAL
            urlBuilder.reset()
            urlBuilder.mode = newMode
            urlBuilder.keyword = query
        }
        onUpdateUrlBuilder()
        currentHelper.refresh()
        setState(STATE_NORMAL)
    }

    override fun onSearchEditTextBackPressed() {
        onBackPressed()
    }

    override fun onReceiveContent(uri: Uri?) {
        val layout = searchLayout ?: return
        uri ?: return
        layout.setSearchMode(SearchLayout.SEARCH_MODE_IMAGE)
        layout.setImageUri(uri)
        setState(STATE_SEARCH)
    }

    override fun onStartDragHandler() {
        setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED, GravityCompat.END)
    }

    override fun onEndDragHandler() {
        setDrawerLockMode(DrawerLayout.LOCK_MODE_UNLOCKED, GravityCompat.END)
        searchBarMover?.returnSearchBarPosition()
    }

    override fun onStateChange(searchBar: SearchBar, newState: Int, oldState: Int, animation: Boolean) {
        val left = leftDrawable ?: return
        val right = rightDrawable ?: return
        val duration = if (animation) ANIMATE_TIME else 0L

        when (oldState) {
            SearchBar.STATE_NORMAL -> {
                left.setArrow(duration)
                right.setDelete(duration)
            }
            SearchBar.STATE_SEARCH, SearchBar.STATE_SEARCH_LIST -> if (newState == SearchBar.STATE_NORMAL) {
                left.setMenu(duration)
                right.setAdd(duration)
            }
        }

        val lockMode = if (newState == STATE_NORMAL || newState == STATE_SIMPLE_SEARCH) {
            DrawerLayout.LOCK_MODE_UNLOCKED
        } else {
            DrawerLayout.LOCK_MODE_LOCKED_CLOSED
        }
        setDrawerLockMode(lockMode, GravityCompat.START)
        setDrawerLockMode(lockMode, GravityCompat.END)
    }

    override fun onChangeSearchMode() {
        searchBarMover?.showSearchBar()
    }

    override fun onSelectImage() {
        selectImageLauncher.launch(PickVisualMediaRequest.Builder().setMediaType(ImageOnly).build())
    }

    // SearchBarMover.Helper
    override fun isValidView(recyclerView: RecyclerView): Boolean = (state == STATE_NORMAL && recyclerView == this.recyclerView) ||
        (state == STATE_SEARCH && recyclerView == searchLayout)

    // SearchBarMover.Helper
    override fun getValidRecyclerView(): RecyclerView? = if (state == STATE_NORMAL || state == STATE_SIMPLE_SEARCH) recyclerView else searchLayout

    // SearchBarMover.Helper
    override fun forceShowSearchBar(): Boolean = state == STATE_SIMPLE_SEARCH || state == STATE_SEARCH_SHOW_LIST

    private fun onGetGalleryListSuccess(result: GalleryListParser.Result, taskId: Int) {
        val currentHelper = helper ?: return
        if (!currentHelper.isCurrentTask(taskId)) return
        val emptyString = getString(
            if (urlBuilder.mode == MODE_SUBSCRIPTION && result.noWatchedTags) {
                R.string.gallery_list_empty_hit_subscription
            } else {
                R.string.gallery_list_empty_hit
            },
        )
        currentHelper.setEmptyString(emptyString)
        if (isTopList) {
            currentHelper.onGetPageData(taskId, result.pages, result.nextPage, null, null, result.galleryInfoList)
        } else {
            currentHelper.onGetPageData(taskId, 0, 0, result.prev, result.next, result.galleryInfoList)
        }
    }

    private fun onGetGalleryListFailure(e: Exception, taskId: Int) {
        helper?.takeIf { it.isCurrentTask(taskId) }?.onGetException(taskId, e)
    }

    @IntDef(STATE_NORMAL, STATE_SIMPLE_SEARCH, STATE_SEARCH, STATE_SEARCH_SHOW_LIST)
    @Retention(AnnotationRetention.SOURCE)
    private annotation class State

    private inner class GetGalleryListListener(
        context: Context,
        private val taskId: Int,
    ) : EhCallback<GalleryListScene, GalleryListParser.Result>(context) {
        override fun onSuccess(result: GalleryListParser.Result) {
            onGetGalleryListSuccess(result, taskId)
        }

        override fun onFailure(e: Exception) {
            onGetGalleryListFailure(e, taskId)
        }

        override fun onCancel() {}
    }

    private class AddToFavoriteListener(context: Context) : EhCallback<GalleryListScene, Unit>(context) {
        override fun onSuccess(result: Unit) {
            showTip(R.string.add_to_favorite_success, LENGTH_SHORT)
        }

        override fun onFailure(e: Exception) {
            showTip(R.string.add_to_favorite_failure, LENGTH_LONG)
        }

        override fun onCancel() {}
    }

    private class RemoveFromFavoriteListener(context: Context) : EhCallback<GalleryListScene, Unit>(context) {
        override fun onSuccess(result: Unit) {
            showTip(R.string.remove_from_favorite_success, LENGTH_SHORT)
        }

        override fun onFailure(e: Exception) {
            showTip(R.string.remove_from_favorite_failure, LENGTH_LONG)
        }

        override fun onCancel() {}
    }

    private inner class QsDrawerHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val key: TextView = itemView.findViewById(R.id.tv_key)
        val option: ImageView = itemView.findViewById(R.id.iv_option)

        init {
            option.setOnLongClickListener {
                val helper = itemTouchHelper ?: return@setOnLongClickListener false
                if (bindingAdapterPosition == RecyclerView.NO_POSITION) return@setOnLongClickListener false
                helper.startDrag(this)
                true
            }
        }
    }

    private inner class QsDrawerAdapter(private val inflater: LayoutInflater) : RecyclerView.Adapter<QsDrawerHolder>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): QsDrawerHolder {
            val holder = QsDrawerHolder(inflater.inflate(R.layout.item_drawer_list, parent, false))
            if (!isTopList) {
                holder.itemView.setOnClickListener {
                    val currentHelper = helper ?: return@setOnClickListener
                    val quickSearch = quickSearchList[holder.bindingAdapterPosition]
                    urlBuilder.set(quickSearch)
                    onUpdateUrlBuilder()
                    val qName = quickSearch.name.orEmpty()
                    val i = qName.lastIndexOf('@')
                    currentHelper.goTo(if (i != -1) qName.substring(i + 1) else null, true)
                    setState(STATE_NORMAL)
                    closeDrawer(GravityCompat.END)
                }
                holder.itemView.setOnLongClickListener {
                    val index = holder.bindingAdapterPosition
                    val quickSearch = quickSearchList[index]
                    PopupMenu(requireContext(), holder.option).apply {
                        inflate(R.menu.quicksearch_option)
                        setOnMenuItemClickListener { item ->
                            if (item.itemId == R.id.menu_qs_remove) {
                                AlertDialog.Builder(requireContext())
                                    .setTitle(R.string.delete_quick_search_title)
                                    .setMessage(getString(R.string.delete_quick_search_message, quickSearch.name))
                                    .setPositiveButton(R.string.delete) { _, _ ->
                                        quickSearchList.removeAt(index)
                                        notifyItemRemoved(index)
                                        updateDrawerView(true)
                                        lifecycleScope.launchIO { EhDB.deleteQuickSearch(quickSearch) }
                                    }
                                    .setNegativeButton(android.R.string.cancel, null)
                                    .show()
                                true
                            } else {
                                false
                            }
                        }
                        show()
                    }
                    true
                }
            } else {
                val keywords = intArrayOf(15, 13, 12, 11)
                holder.itemView.setOnClickListener {
                    val currentHelper = helper ?: return@setOnClickListener
                    val keyword = keywords[holder.bindingAdapterPosition].toString()
                    Settings.putDefaultTopList(keyword)
                    urlBuilder.keyword = keyword
                    onUpdateUrlBuilder()
                    currentHelper.refresh()
                    setState(STATE_NORMAL)
                    closeDrawer(GravityCompat.END)
                }
            }
            return holder
        }

        override fun onBindViewHolder(holder: QsDrawerHolder, position: Int) {
            if (!isTopList) {
                holder.key.text = quickSearchList[position].name
            } else {
                val toplists = intArrayOf(
                    R.string.toplist_yesterday,
                    R.string.toplist_pastmonth,
                    R.string.toplist_pastyear,
                    R.string.toplist_alltime,
                )
                holder.key.text = getString(toplists[position])
                holder.option.isVisible = false
            }
        }

        override fun getItemId(position: Int): Long = if (isTopList) position.toLong() else quickSearchList[position].id ?: position.toLong()

        override fun getItemCount(): Int = if (isTopList) 4 else quickSearchList.size
    }

    private abstract inner class UrlSuggestion : Suggestion() {
        override fun getText(textView: TextView): CharSequence? = if (textView.id == android.R.id.text1) {
            val bookImage = AppCompatResources.getDrawable(textView.context, R.drawable.v_book_open_x24)
            SpannableStringBuilder("    ").apply {
                append(getString(R.string.gallery_list_search_bar_open_gallery))
                if (bookImage != null) {
                    val imageSize = (textView.textSize * 1.25).toInt()
                    bookImage.setBounds(0, 0, imageSize, imageSize)
                    setSpan(ImageSpan(bookImage), 1, 2, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
        } else {
            null
        }

        override fun onClick() {
            startScene(createAnnouncer())
            if (state == STATE_SIMPLE_SEARCH) {
                setState(STATE_NORMAL)
            } else if (state == STATE_SEARCH_SHOW_LIST) {
                setState(STATE_SEARCH)
            }
        }

        abstract fun createAnnouncer(): Announcer
    }

    private inner class GalleryDetailUrlSuggestion(
        private val gid: Long,
        private val token: String,
    ) : UrlSuggestion() {
        override fun createAnnouncer(): Announcer {
            val args = Bundle().apply {
                putString(GalleryDetailScene.KEY_ACTION, GalleryDetailScene.ACTION_GID_TOKEN)
                putLong(GalleryDetailScene.KEY_GID, gid)
                putString(GalleryDetailScene.KEY_TOKEN, token)
            }
            return Announcer(GalleryDetailScene::class.java, args)
        }
    }

    private inner class GalleryPageUrlSuggestion(
        private val gid: Long,
        private val pToken: String,
        private val page: Int,
    ) : UrlSuggestion() {
        override fun createAnnouncer(): Announcer {
            val args = Bundle().apply {
                putString(ProgressScene.KEY_ACTION, ProgressScene.ACTION_GALLERY_TOKEN)
                putLong(ProgressScene.KEY_GID, gid)
                putString(ProgressScene.KEY_PTOKEN, pToken)
                putInt(ProgressScene.KEY_PAGE, page)
            }
            return Announcer(ProgressScene::class.java, args)
        }
    }

    private inner class GalleryListAdapter(
        inflater: LayoutInflater,
        resources: Resources,
        recyclerView: RecyclerView,
        type: Int,
    ) : GalleryAdapter(inflater, resources, recyclerView, type, true) {
        override fun getItemCount(): Int = helper?.size ?: 0

        override fun onItemClick(view: View, position: Int) {
            this@GalleryListScene.onItemClick(view, position)
        }

        override fun onItemLongClick(view: View, position: Int): Boolean = this@GalleryListScene.onItemLongClick(position)

        override fun getDataAt(position: Int): GalleryInfo? = helper?.dataAt(position)
    }

    private inner class GalleryListHelper : GalleryInfoContentHelper() {
        override fun getPageData(
            taskId: Int,
            type: Int,
            page: Int,
            index: String?,
            isNext: Boolean,
        ) {
            if (mainActivity == null || helper == null) return
            if (isTopList) {
                urlBuilder.setJumpTo(page.toString())
            } else {
                urlBuilder.setIndex(index, isNext)
                urlBuilder.setJumpTo(jumpTo)
            }
            val url = urlBuilder.build()
            EhRequest().apply {
                setMethod(EhClient.METHOD_GET_GALLERY_LIST)
                setCallback(GetGalleryListListener(context, taskId))
                setArgs(url)
            }.enqueue(this@GalleryListScene)
        }

        override val context
            get() = requireContext()

        @SuppressLint("NotifyDataSetChanged")
        override fun notifyDataSetChanged() {
            adapter?.notifyDataSetChanged()
        }

        override fun notifyItemRangeInserted(positionStart: Int, itemCount: Int) {
            adapter?.notifyItemRangeInserted(positionStart, itemCount)
        }

        override fun onShowView(hiddenView: View, shownView: View) {
            searchBarMover?.showSearchBar()
            showActionFab()
        }

        override fun isDuplicate(d1: GalleryInfo?, d2: GalleryInfo?): Boolean = d1 != null && d2 != null && d1.gid == d2.gid

        override fun onScrollToPosition(position: Int) {
            if (position == 0) {
                searchBarMover?.showSearchBar()
                showActionFab()
            }
        }
    }

    private inner class GalleryListQSItemTouchHelperCallback(private val qsAdapter: QsDrawerAdapter) : ItemTouchHelper.Callback() {
        private var dragStartPos = RecyclerView.NO_POSITION
        private var dragEndPos = RecyclerView.NO_POSITION

        override fun getMovementFlags(
            recyclerView: RecyclerView,
            viewHolder: RecyclerView.ViewHolder,
        ): Int = makeMovementFlags(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0)

        override fun isLongPressDragEnabled(): Boolean = false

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
            quickSearchList.add(toPosition, quickSearchList.removeAt(fromPosition))
            qsAdapter.notifyItemMoved(fromPosition, toPosition)
            return true
        }

        override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
            super.clearView(recyclerView, viewHolder)
            val from = dragStartPos
            val to = dragEndPos
            dragStartPos = RecyclerView.NO_POSITION
            dragEndPos = RecyclerView.NO_POSITION
            if (from != RecyclerView.NO_POSITION && to != RecyclerView.NO_POSITION && from != to) {
                lifecycleScope.launchIO { EhDB.moveQuickSearch(from, to) }
            }
        }

        override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {}
    }

    companion object {
        const val KEY_ACTION = "action"
        const val ACTION_HOMEPAGE = "action_homepage"
        const val ACTION_SUBSCRIPTION = "action_subscription"
        const val ACTION_WHATS_HOT = "action_whats_hot"
        const val ACTION_TOP_LIST = "action_top_list"
        const val ACTION_LIST_URL_BUILDER = "action_list_url_builder"
        const val KEY_LIST_URL_BUILDER = "list_url_builder"
        const val KEY_HAS_FIRST_REFRESH = "has_first_refresh"
        const val KEY_STATE = "state"
        private const val BACK_PRESSED_INTERVAL = 2000
        private const val STATE_NORMAL = 0
        private const val STATE_SIMPLE_SEARCH = 1
        private const val STATE_SEARCH = 2
        private const val STATE_SEARCH_SHOW_LIST = 3
        private const val ANIMATE_TIME = 300L

        private fun getSuitableTitleForUrlBuilder(
            resources: Resources,
            urlBuilder: ListUrlBuilder,
            appName: Boolean,
        ): String? {
            val keyword = urlBuilder.keyword
            val category = urlBuilder.category
            val noFilters = EhUtils.NONE == category &&
                keyword.isNullOrEmpty() &&
                urlBuilder.advanceSearch == -1 &&
                urlBuilder.minRating == -1 &&
                urlBuilder.pageFrom == -1 &&
                urlBuilder.pageTo == -1
            return when {
                urlBuilder.mode == ListUrlBuilder.MODE_NORMAL && noFilters ->
                    resources.getString(if (appName) R.string.app_name else R.string.homepage)
                urlBuilder.mode == MODE_SUBSCRIPTION && noFilters ->
                    resources.getString(R.string.subscription)
                urlBuilder.mode == MODE_WHATS_HOT ->
                    resources.getString(R.string.whats_hot)
                urlBuilder.mode == MODE_TOPLIST -> when (keyword) {
                    "11" -> resources.getString(R.string.toplist_alltime)
                    "12" -> resources.getString(R.string.toplist_pastyear)
                    "13" -> resources.getString(R.string.toplist_pastmonth)
                    "15" -> resources.getString(R.string.toplist_yesterday)
                    else -> null
                }
                !keyword.isNullOrEmpty() -> keyword
                MathUtils.hammingWeight(category) == 1 -> EhUtils.getCategory(category)
                else -> null
            }
        }

        fun startScene(scene: SceneFragment, lub: ListUrlBuilder?) {
            scene.startScene(getStartAnnouncer(lub))
        }

        fun getStartAnnouncer(lub: ListUrlBuilder?): Announcer {
            val args = Bundle().apply {
                putString(KEY_ACTION, ACTION_LIST_URL_BUILDER)
                putParcelable(KEY_LIST_URL_BUILDER, lub)
            }
            return Announcer(GalleryListScene::class.java, args)
        }
    }
}
