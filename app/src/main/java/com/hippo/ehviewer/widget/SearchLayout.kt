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
) : EasyRecyclerView(
    context,
    attrs,
    defStyle,
),
    CompoundButton.OnCheckedChangeListener,
    View.OnClickListener,
    ImageSearchLayout.Helper,
    OnTabSelectedListener {
    private var inflater: LayoutInflater? = null

    @SearchMode
    private var searchMode = SEARCH_MODE_NORMAL
    private var enableAdvance = false
    private var normalView: View? = null
    private var categoryTable: CategoryTable? = null
    private var normalSearchMode: RadioGridGroup? = null
    private var normalSearchModeHelp: ImageView? = null

    @SuppressLint("UseSwitchCompatOrMaterialCode")
    private var enableAdvanceSwitch: Switch? = null
    private var advanceView: View? = null
    private var tableAdvanceSearch: AdvanceSearchTable? = null
    private var imageView: ImageSearchLayout? = null
    private var actionView: View? = null
    private var action: TabLayout? = null
    private var layoutManager: LinearLayoutManager? = null
    private var adapter: SearchAdapter? = null
    private var helper: Helper? = null

    init {
        val resources = context.resources
        inflater = LayoutInflater.from(context)
        layoutManager = SearchLayoutManager(context)
        adapter = SearchAdapter()
        adapter!!.setHasStableIds(true)
        setLayoutManager(layoutManager)
        setAdapter(adapter)
        setHasFixedSize(true)
        setClipToPadding(false)
        (itemAnimator as DefaultItemAnimator?)!!.supportsChangeAnimations = false
        val interval = resources.getDimensionPixelOffset(R.dimen.search_layout_interval)
        val paddingH = resources.getDimensionPixelOffset(R.dimen.search_layout_margin_h)
        val paddingV = resources.getDimensionPixelOffset(R.dimen.search_layout_margin_v)
        val decoration = MarginItemDecoration(
            interval,
            paddingH,
            paddingV,
            paddingH,
            paddingV,
        )
        addItemDecoration(decoration)
        decoration.applyPaddings(this)

        // Create normal view
        val inflatedNormalView = inflater!!.inflate(R.layout.search_normal, null)
        normalView = inflatedNormalView
        categoryTable = inflatedNormalView.findViewById(R.id.search_category_table)
        normalSearchMode = inflatedNormalView.findViewById(R.id.normal_search_mode)
        normalSearchModeHelp = inflatedNormalView.findViewById(R.id.normal_search_mode_help)
        enableAdvanceSwitch = inflatedNormalView.findViewById(R.id.search_enable_advance)
        normalSearchModeHelp!!.setOnClickListener(this)
        enableAdvanceSwitch!!.setOnCheckedChangeListener(this)
        enableAdvanceSwitch!!.setSwitchPadding(resources.getDimensionPixelSize(R.dimen.switch_padding))

        // Create advance view
        advanceView = inflater!!.inflate(R.layout.search_advance, null)
        tableAdvanceSearch = advanceView!!.findViewById(R.id.search_advance_search_table)

        // Create image view
        imageView = inflater!!.inflate(R.layout.search_image, null) as ImageSearchLayout
        imageView!!.setHelper(this)

        // Create action view
        actionView = inflater!!.inflate(R.layout.search_action, null)
        actionView!!.setLayoutParams(
            LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT,
            ),
        )
        action = actionView!!.findViewById(R.id.action)
        action!!.addOnTabSelectedListener(this)
    }

    fun setHelper(helper: Helper?) {
        this.helper = helper
    }

    fun scrollSearchContainerToTop() {
        layoutManager!!.scrollToPositionWithOffset(0, 0)
    }

    fun setImageUri(imageUri: Uri?) {
        imageView!!.setImageUri(imageUri)
    }

    fun setNormalSearchMode(id: Int) {
        normalSearchMode!!.check(id)
    }

    override fun onSelectImage() {
        if (helper != null) {
            helper!!.onSelectImage()
        }
    }

    override fun dispatchSaveInstanceState(container: SparseArray<Parcelable>) {
        super.dispatchSaveInstanceState(container)
        normalView!!.saveHierarchyState(container)
        advanceView!!.saveHierarchyState(container)
        imageView!!.saveHierarchyState(container)
        actionView!!.saveHierarchyState(container)
    }

    override fun dispatchRestoreInstanceState(container: SparseArray<Parcelable>) {
        super.dispatchRestoreInstanceState(container)
        normalView!!.restoreHierarchyState(container)
        advanceView!!.restoreHierarchyState(container)
        imageView!!.restoreHierarchyState(container)
        actionView!!.restoreHierarchyState(container)
    }

    override fun onSaveInstanceState(): Parcelable {
        val state = Bundle()
        state.putParcelable(STATE_KEY_SUPER, super.onSaveInstanceState())
        state.putInt(STATE_KEY_SEARCH_MODE, searchMode)
        state.putBoolean(STATE_KEY_ENABLE_ADVANCE, enableAdvance)
        return state
    }

    override fun onRestoreInstanceState(state: Parcelable) {
        if (state is Bundle) {
            super.onRestoreInstanceState(state.getParcelableCompat(STATE_KEY_SUPER)!!)
            searchMode = state.getInt(STATE_KEY_SEARCH_MODE)
            enableAdvance = state.getBoolean(STATE_KEY_ENABLE_ADVANCE)
        }
    }

    override fun onCheckedChanged(buttonView: CompoundButton, isChecked: Boolean) {
        if (buttonView === enableAdvanceSwitch) {
            post {
                enableAdvance = isChecked
                if (searchMode == SEARCH_MODE_NORMAL) {
                    if (enableAdvance) {
                        adapter!!.notifyItemInserted(1)
                    } else {
                        adapter!!.notifyItemRemoved(1)
                    }
                    if (helper != null) {
                        helper!!.onChangeSearchMode()
                    }
                }
            }
        }
    }

    fun formatListUrlBuilder(urlBuilder: ListUrlBuilder, query: String?) {
        urlBuilder.reset()
        when (searchMode) {
            SEARCH_MODE_NORMAL -> {
                val nsMode = normalSearchMode!!.checkedRadioButtonId
                when (nsMode) {
                    R.id.search_subscription_search -> {
                        urlBuilder.mode = ListUrlBuilder.MODE_SUBSCRIPTION
                    }
                    R.id.search_specify_uploader -> {
                        urlBuilder.mode = ListUrlBuilder.MODE_UPLOADER
                    }
                    R.id.search_specify_tag -> {
                        urlBuilder.mode = ListUrlBuilder.MODE_TAG
                    }
                    else -> {
                        urlBuilder.mode = ListUrlBuilder.MODE_NORMAL
                    }
                }
                urlBuilder.keyword = query
                urlBuilder.category = categoryTable!!.category
                if (enableAdvance) {
                    urlBuilder.advanceSearch = tableAdvanceSearch!!.advanceSearch
                    urlBuilder.minRating = tableAdvanceSearch!!.minRating
                    val pageFrom = tableAdvanceSearch!!.pageFrom
                    val pageTo = tableAdvanceSearch!!.pageTo
                    if (pageFrom != -1 && pageFrom > 1000) {
                        throw EhException(getString(R.string.search_sp_err0))
                    } else if (pageTo != -1 && pageTo < 10) {
                        throw EhException(getString(R.string.search_sp_err1))
                    } else if (pageFrom != -1 && pageTo != -1 && pageTo - pageFrom < 20) {
                        throw EhException(getString(R.string.search_sp_err2))
                    } else if (pageFrom != -1 && pageTo != -1 && pageFrom.toFloat() / pageTo > 0.5) {
                        throw EhException(getString(R.string.search_sp_err3))
                    }
                    urlBuilder.pageFrom = pageFrom
                    urlBuilder.pageTo = pageTo
                }
            }
            SEARCH_MODE_IMAGE -> {
                urlBuilder.mode = ListUrlBuilder.MODE_IMAGE_SEARCH
                imageView!!.formatListUrlBuilder(urlBuilder)
            }
        }
    }

    override fun onClick(v: View) {
        if (normalSearchModeHelp === v) {
            AlertDialog.Builder(context)
                .setMessage(R.string.search_tip)
                .show()
        }
    }

    override fun onTabSelected(tab: TabLayout.Tab) {
        post { setSearchMode(tab.position) }
    }

    fun setSearchMode(@SearchMode mode: Int) {
        val oldItemCount = adapter!!.getItemCount()
        searchMode = mode
        val newItemCount = adapter!!.getItemCount()
        adapter!!.notifyItemRangeRemoved(0, oldItemCount - 1)
        adapter!!.notifyItemRangeInserted(0, newItemCount - 1)
        if (helper != null) {
            helper!!.onChangeSearchMode()
        }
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
            var count = SEARCH_ITEM_COUNT_ARRAY[searchMode]
            if (searchMode == SEARCH_MODE_NORMAL && !enableAdvance) {
                count--
            }
            return count
        }

        override fun getItemViewType(position: Int): Int {
            var type = SEARCH_ITEM_TYPE[searchMode][position]
            if (searchMode == SEARCH_MODE_NORMAL && position == 1 && !enableAdvance) {
                type = ITEM_TYPE_ACTION
            }
            return type
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SimpleHolder {
            val view: View?
            if (viewType == ITEM_TYPE_ACTION) {
                ViewUtils.removeFromParent(actionView)
                view = actionView
            } else {
                view = inflater!!.inflate(R.layout.search_category, parent, false)
                val title = view.findViewById<TextView>(R.id.category_title)
                val content = view.findViewById<FrameLayout>(R.id.category_content)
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
            return SimpleHolder(view!!)
        }

        override fun onBindViewHolder(holder: SimpleHolder, position: Int) {
            if (holder.itemViewType == ITEM_TYPE_ACTION) {
                action!!.selectTab(action!!.getTabAt(searchMode))
            }
        }

        override fun getItemId(position: Int): Long {
            var type = SEARCH_ITEM_TYPE[searchMode][position]
            if (searchMode == SEARCH_MODE_NORMAL && position == 1 && !enableAdvance) {
                type = ITEM_TYPE_ACTION
            }
            return type.toLong()
        }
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
