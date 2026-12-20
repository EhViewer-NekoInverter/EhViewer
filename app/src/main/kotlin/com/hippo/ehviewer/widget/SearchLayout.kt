/*
 * Copyright (C) 2015 Hippo Seven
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
package com.hippo.ehviewer.widget

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Parcelable
import android.util.AttributeSet
import android.util.Log
import android.util.SparseArray
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.Switch
import android.widget.TextView
import androidx.annotation.IntDef
import androidx.appcompat.app.AlertDialog
import androidx.recyclerview.widget.DefaultItemAnimator
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.tabs.TabLayout
import com.google.android.material.tabs.TabLayout.OnTabSelectedListener
import com.hippo.easyrecyclerview.EasyRecyclerView
import com.hippo.easyrecyclerview.MarginItemDecoration
import com.hippo.easyrecyclerview.SimpleHolder
import com.hippo.ehviewer.GetText.getString
import com.hippo.ehviewer.R
import com.hippo.ehviewer.client.data.ListUrlBuilder
import com.hippo.ehviewer.client.exception.EhException
import com.hippo.util.getParcelableCompat
import com.hippo.widget.RadioGridGroup
import com.hippo.yorozuya.ViewUtils

@SuppressLint("InflateParams")
class SearchLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyle: Int = 0,
) : EasyRecyclerView(context, attrs, defStyle),
    ImageSearchLayout.Helper,
    OnTabSelectedListener {
    private val inflater: LayoutInflater = LayoutInflater.from(context)

    @SearchMode
    private var searchMode = SEARCH_MODE_NORMAL
    private var enableAdvance = false
    private val normalView: View
    private val categoryTable: CategoryTable
    private val normalSearchMode: RadioGridGroup
    private val normalSearchModeHelp: ImageView

    @SuppressLint("UseSwitchCompatOrMaterialCode")
    private val enableAdvanceSwitch: Switch
    private val advanceView: View
    private val tableAdvanceSearch: AdvanceSearchTable
    private val imageView: ImageSearchLayout
    private val actionView: View
    private val action: TabLayout
    private val searchLayoutManager = SearchLayoutManager(context)
    private val searchAdapter = SearchAdapter()
    private var helper: Helper? = null

    init {
        val resources = context.resources
        searchAdapter.setHasStableIds(true)
        layoutManager = searchLayoutManager
        adapter = searchAdapter
        setHasFixedSize(true)
        clipToPadding = false
        (itemAnimator as? DefaultItemAnimator)?.supportsChangeAnimations = false
        val interval = resources.getDimensionPixelOffset(R.dimen.search_layout_interval)
        val paddingH = resources.getDimensionPixelOffset(R.dimen.search_layout_margin_h)
        val paddingV = resources.getDimensionPixelOffset(R.dimen.search_layout_margin_v)
        val decoration = MarginItemDecoration(interval, paddingH, paddingV, paddingH, paddingV)
        addItemDecoration(decoration)
        decoration.applyPaddings(this)

        // Create normal view
        normalView = inflater.inflate(R.layout.search_normal, null)
        categoryTable = normalView.findViewById(R.id.search_category_table)
        normalSearchMode = normalView.findViewById(R.id.normal_search_mode)
        normalSearchModeHelp = normalView.findViewById<ImageView>(R.id.normal_search_mode_help).apply {
            setOnClickListener {
                AlertDialog.Builder(context)
                    .setMessage(R.string.search_tip)
                    .show()
            }
        }
        enableAdvanceSwitch = normalView.findViewById<Switch>(R.id.search_enable_advance).apply {
            switchPadding = resources.getDimensionPixelSize(R.dimen.switch_padding)
            setOnCheckedChangeListener { _, isChecked ->
                post {
                    enableAdvance = isChecked
                    if (searchMode == SEARCH_MODE_NORMAL) {
                        if (enableAdvance) {
                            searchAdapter.notifyItemInserted(1)
                        } else {
                            searchAdapter.notifyItemRemoved(1)
                        }
                        helper?.onChangeSearchMode()
                    }
                }
            }
        }

        // Create advance view
        advanceView = inflater.inflate(R.layout.search_advance, null)
        tableAdvanceSearch = advanceView.findViewById(R.id.search_advance_search_table)

        // Create image view
        imageView = (inflater.inflate(R.layout.search_image, null) as ImageSearchLayout).apply {
            setHelper(this@SearchLayout)
        }

        // Create action view
        actionView = inflater.inflate(R.layout.search_action, null).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        }
        action = actionView.findViewById<TabLayout>(R.id.action).apply {
            addOnTabSelectedListener(this@SearchLayout)
        }
    }

    fun setHelper(helper: Helper?) {
        this.helper = helper
    }

    fun scrollSearchContainerToTop() {
        searchLayoutManager.scrollToPositionWithOffset(0, 0)
    }

    fun setImageUri(imageUri: Uri?) {
        imageView.setImageUri(imageUri)
    }

    fun setNormalSearchMode(id: Int) {
        normalSearchMode.check(id)
    }

    override fun onSelectImage() {
        helper?.onSelectImage()
    }

    override fun dispatchSaveInstanceState(container: SparseArray<Parcelable>) {
        super.dispatchSaveInstanceState(container)
        normalView.saveHierarchyState(container)
        advanceView.saveHierarchyState(container)
        imageView.saveHierarchyState(container)
        actionView.saveHierarchyState(container)
    }

    override fun dispatchRestoreInstanceState(container: SparseArray<Parcelable>) {
        super.dispatchRestoreInstanceState(container)
        normalView.restoreHierarchyState(container)
        advanceView.restoreHierarchyState(container)
        imageView.restoreHierarchyState(container)
        actionView.restoreHierarchyState(container)
    }

    override fun onSaveInstanceState(): Parcelable = Bundle().apply {
        putParcelable(STATE_KEY_SUPER, super.onSaveInstanceState())
        putInt(STATE_KEY_SEARCH_MODE, searchMode)
        putBoolean(STATE_KEY_ENABLE_ADVANCE, enableAdvance)
    }

    override fun onRestoreInstanceState(state: Parcelable) {
        if (state is Bundle) {
            state.getParcelableCompat<Parcelable>(STATE_KEY_SUPER)?.let { super.onRestoreInstanceState(it) }
            searchMode = state.getInt(STATE_KEY_SEARCH_MODE)
            enableAdvance = state.getBoolean(STATE_KEY_ENABLE_ADVANCE)
        }
    }

    fun formatListUrlBuilder(urlBuilder: ListUrlBuilder, query: String?) {
        urlBuilder.reset()
        when (searchMode) {
            SEARCH_MODE_NORMAL -> {
                urlBuilder.mode = when (normalSearchMode.checkedRadioButtonId) {
                    R.id.search_subscription_search -> ListUrlBuilder.MODE_SUBSCRIPTION
                    R.id.search_specify_uploader -> ListUrlBuilder.MODE_UPLOADER
                    R.id.search_specify_tag -> ListUrlBuilder.MODE_TAG
                    else -> ListUrlBuilder.MODE_NORMAL
                }
                urlBuilder.keyword = query
                urlBuilder.category = categoryTable.category
                if (enableAdvance) {
                    urlBuilder.advanceSearch = tableAdvanceSearch.advanceSearch
                    urlBuilder.minRating = tableAdvanceSearch.minRating
                    val pageFrom = tableAdvanceSearch.pageFrom
                    val pageTo = tableAdvanceSearch.pageTo
                    when {
                        pageFrom != -1 && pageFrom > 1000 -> throw EhException(getString(R.string.search_sp_err0))
                        pageTo != -1 && pageTo < 10 -> throw EhException(getString(R.string.search_sp_err1))
                        pageFrom != -1 && pageTo != -1 && pageTo - pageFrom < 20 -> throw EhException(getString(R.string.search_sp_err2))
                        pageFrom != -1 && pageTo != -1 && pageFrom.toFloat() / pageTo > 0.5f -> throw EhException(getString(R.string.search_sp_err3))
                    }
                    urlBuilder.pageFrom = pageFrom
                    urlBuilder.pageTo = pageTo
                }
            }
            SEARCH_MODE_IMAGE -> {
                urlBuilder.mode = ListUrlBuilder.MODE_IMAGE_SEARCH
                imageView.formatListUrlBuilder(urlBuilder)
            }
        }
    }

    override fun onTabSelected(tab: TabLayout.Tab) {
        post { setSearchMode(tab.position) }
    }

    fun setSearchMode(@SearchMode mode: Int) {
        val oldItemCount = searchAdapter.itemCount
        searchMode = mode
        val newItemCount = searchAdapter.itemCount
        searchAdapter.notifyItemRangeRemoved(0, oldItemCount - 1)
        searchAdapter.notifyItemRangeInserted(0, newItemCount - 1)
        helper?.onChangeSearchMode()
    }

    override fun onTabUnselected(tab: TabLayout.Tab) {}
    override fun onTabReselected(tab: TabLayout.Tab) {}

    @IntDef(SEARCH_MODE_NORMAL, SEARCH_MODE_IMAGE)
    @Retention(AnnotationRetention.SOURCE)
    private annotation class SearchMode

    interface Helper {
        fun onChangeSearchMode()
        fun onSelectImage()
    }

    internal class SearchLayoutManager(context: Context?) : LinearLayoutManager(context) {
        override fun onLayoutChildren(recycler: Recycler, state: State) {
            try {
                super.onLayoutChildren(recycler, state)
            } catch (e: IndexOutOfBoundsException) {
                Log.e("SearchLayout", "Error", e)
            }
        }
    }

    private inner class SearchAdapter : Adapter<SimpleHolder>() {
        override fun getItemCount(): Int {
            val count = SEARCH_ITEM_COUNT_ARRAY[searchMode]
            return if (searchMode == SEARCH_MODE_NORMAL && !enableAdvance) count - 1 else count
        }

        override fun getItemViewType(position: Int): Int = if (searchMode == SEARCH_MODE_NORMAL && position == 1 && !enableAdvance) {
            ITEM_TYPE_ACTION
        } else {
            SEARCH_ITEM_TYPE[searchMode][position]
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SimpleHolder {
            val view = if (viewType == ITEM_TYPE_ACTION) {
                ViewUtils.removeFromParent(actionView)
                actionView
            } else {
                inflater.inflate(R.layout.search_category, parent, false).also { categoryView ->
                    val title = categoryView.findViewById<TextView>(R.id.category_title)
                    val content = categoryView.findViewById<FrameLayout>(R.id.category_content)
                    when (viewType) {
                        ITEM_TYPE_NORMAL -> {
                            title.setText(R.string.search_normal)
                            ViewUtils.removeFromParent(normalView)
                            content.addView(normalView)
                        }
                        ITEM_TYPE_NORMAL_ADVANCE -> {
                            title.setText(R.string.search_advance)
                            ViewUtils.removeFromParent(advanceView)
                            content.addView(advanceView)
                        }
                        ITEM_TYPE_IMAGE -> {
                            title.setText(R.string.search_image)
                            ViewUtils.removeFromParent(imageView)
                            content.addView(imageView)
                        }
                    }
                }
            }
            return SimpleHolder(view)
        }

        override fun onBindViewHolder(holder: SimpleHolder, position: Int) {
            if (holder.itemViewType == ITEM_TYPE_ACTION) {
                action.selectTab(action.getTabAt(searchMode))
            }
        }

        override fun getItemId(position: Int): Long = getItemViewType(position).toLong()
    }

    companion object {
        const val SEARCH_MODE_NORMAL = 0
        const val SEARCH_MODE_IMAGE = 1
        private const val STATE_KEY_SUPER = "super"
        private const val STATE_KEY_SEARCH_MODE = "search_mode"
        private const val STATE_KEY_ENABLE_ADVANCE = "enable_advance"
        private const val ITEM_TYPE_NORMAL = 0
        private const val ITEM_TYPE_NORMAL_ADVANCE = 1
        private const val ITEM_TYPE_IMAGE = 2
        private const val ITEM_TYPE_ACTION = 3
        private val SEARCH_ITEM_COUNT_ARRAY = intArrayOf(
            3,
            2,
        )
        private val SEARCH_ITEM_TYPE = arrayOf(
            intArrayOf(ITEM_TYPE_NORMAL, ITEM_TYPE_NORMAL_ADVANCE, ITEM_TYPE_ACTION),
            intArrayOf(
                ITEM_TYPE_IMAGE,
                ITEM_TYPE_ACTION,
            ),
        )
    }
}
