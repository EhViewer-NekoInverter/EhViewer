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
import android.content.res.Resources
import android.util.TypedValue.COMPLEX_UNIT_PX
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.annotation.IntDef
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.StaggeredGridLayoutManager
import com.hippo.drawable.TriangleDrawable
import com.hippo.easyrecyclerview.MarginItemDecoration
import com.hippo.ehviewer.R
import com.hippo.ehviewer.Settings
import com.hippo.ehviewer.client.EhUtils
import com.hippo.ehviewer.client.data.GalleryInfo
import com.hippo.ehviewer.client.getThumbKey
import com.hippo.ehviewer.client.thumbUrl
import com.hippo.ehviewer.download.DownloadManager as downloadManager
import com.hippo.ehviewer.widget.TileThumb
import com.hippo.widget.recyclerview.AutoStaggeredGridLayoutManager
import com.hippo.yorozuya.ViewUtils

@SuppressLint("InflateParams")
internal abstract class GalleryAdapter(
    private val inflater: LayoutInflater,
    private val resources: Resources,
    private val recyclerView: RecyclerView,
    type: Int,
    private val showFavourited: Boolean,
) : RecyclerView.Adapter<GalleryHolder>() {
    private val layoutManager = AutoStaggeredGridLayoutManager(0, StaggeredGridLayoutManager.VERTICAL)
    private val paddingTopSB = resources.getDimensionPixelOffset(R.dimen.gallery_padding_top_search_bar)
    private val listThumbWidth: Int
    private val listThumbHeight: Int
    private val listDecoration by lazy {
        val interval = resources.getDimensionPixelOffset(R.dimen.gallery_list_interval)
        val paddingH = resources.getDimensionPixelOffset(R.dimen.gallery_list_margin_h)
        val paddingV = resources.getDimensionPixelOffset(R.dimen.gallery_list_margin_v)
        MarginItemDecoration(interval, paddingH, paddingV, paddingH, paddingV)
    }
    private val gridDecoration by lazy {
        val interval = resources.getDimensionPixelOffset(R.dimen.gallery_grid_interval)
        val paddingH = resources.getDimensionPixelOffset(R.dimen.gallery_grid_margin_h)
        val paddingV = resources.getDimensionPixelOffset(R.dimen.gallery_grid_margin_v)
        MarginItemDecoration(interval, paddingH, paddingV, paddingH, paddingV)
    }
    private var currentType = TYPE_INVALID

    var type: Int
        get() = currentType

        @SuppressLint("NotifyDataSetChanged")
        set(value) {
            if (value == currentType) return
            currentType = value
            when (value) {
                TYPE_LIST -> {
                    layoutManager.setColumnSize(Settings.detailSize)
                    layoutManager.setStrategy(AutoStaggeredGridLayoutManager.STRATEGY_MIN_SIZE)
                    recyclerView.removeItemDecoration(gridDecoration)
                    recyclerView.addItemDecoration(listDecoration)
                    notifyDataSetChanged()
                }
                TYPE_GRID -> {
                    layoutManager.setColumnSize(Settings.thumbSize)
                    layoutManager.setStrategy(AutoStaggeredGridLayoutManager.STRATEGY_SUITABLE_SIZE)
                    recyclerView.removeItemDecoration(listDecoration)
                    recyclerView.addItemDecoration(gridDecoration)
                    notifyDataSetChanged()
                }
            }
        }

    init {
        recyclerView.adapter = this
        recyclerView.layoutManager = layoutManager
        val calculator = inflater.inflate(R.layout.item_gallery_list_thumb_height, null)
        ViewUtils.measureView(calculator, 1024, ViewGroup.LayoutParams.WRAP_CONTENT)
        listThumbHeight = calculator.measuredHeight
        listThumbWidth = listThumbHeight * 2 / 3
        this.type = type
        adjustPaddings()
    }

    private fun adjustPaddings() {
        recyclerView.setPadding(
            recyclerView.paddingLeft,
            recyclerView.paddingTop + paddingTopSB,
            recyclerView.paddingRight,
            recyclerView.paddingBottom,
        )
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): GalleryHolder {
        val layoutId = when (viewType) {
            TYPE_LIST -> R.layout.item_gallery_list
            TYPE_GRID -> R.layout.item_gallery_grid
            else -> throw IllegalStateException("Unexpected value: $viewType")
        }
        val holder = GalleryHolder(inflater.inflate(layoutId, parent, false))

        when (viewType) {
            TYPE_LIST -> {
                holder.thumb.layoutParams = holder.thumb.layoutParams.apply {
                    width = listThumbWidth
                    height = listThumbHeight
                }
                holder.title.maxLines = if (Settings.listTitleSingleLine) 1 else 2
            }
            TYPE_GRID -> {
                val columnWidth = Settings.thumbSize
                val textSize = columnWidth / 14f
                holder.category.layoutParams = holder.category.layoutParams.apply {
                    width = columnWidth / 5
                    height = (width * 0.75).toInt()
                }
                holder.simpleLanguage.setTextSize(COMPLEX_UNIT_PX, textSize)
                holder.pages.setTextSize(COMPLEX_UNIT_PX, textSize)
                holder.title.setTextSize(COMPLEX_UNIT_PX, textSize)
                holder.title.maxLines = 2
            }
        }
        holder.card.setOnClickListener {
            onItemClick(holder.itemView, holder.bindingAdapterPosition)
        }
        holder.card.setOnLongClickListener {
            onItemLongClick(holder.itemView, holder.bindingAdapterPosition)
        }
        return holder
    }

    abstract fun onItemClick(view: View, position: Int)
    abstract fun onItemLongClick(view: View, position: Int): Boolean
    override fun getItemViewType(position: Int): Int = currentType

    abstract fun getDataAt(position: Int): GalleryInfo?

    @SuppressLint("SetTextI18n")
    override fun onBindViewHolder(holder: GalleryHolder, position: Int) {
        val gi = getDataAt(position) ?: return
        when (currentType) {
            TYPE_LIST -> {
                gi.thumbUrl?.let { holder.thumb.load(getThumbKey(gi.gid), it, hardware = false) }
                holder.title.text = EhUtils.getSuitableTitle(gi)
                holder.uploader?.apply {
                    alpha = if (gi.disowned) .5f else 1f
                    text = gi.uploader?.takeIf { it.isNotEmpty() }
                    isVisible = !gi.uploader.isNullOrEmpty()
                }
                holder.note?.text = gi.favoriteNote
                holder.rating.rating = gi.rating
                val category = holder.category
                val newCategoryText = EhUtils.getCategory(gi.category)
                if (newCategoryText != category.text.toString()) {
                    category.text = newCategoryText
                    category.setBackgroundColor(EhUtils.getCategoryColor(gi.category))
                }
                holder.posted?.text = gi.posted
                val showPages = gi.pages != 0 && Settings.showGalleryPages
                holder.pages.text = if (showPages) "${gi.pages}P" else null
                holder.pages.isVisible = showPages
                holder.simpleLanguage.text = gi.simpleLanguage?.takeIf { it.isNotEmpty() }
                holder.simpleLanguage.isVisible = !gi.simpleLanguage.isNullOrEmpty()
                holder.favourited?.isVisible = showFavourited && gi.favoriteSlot in -1..10
                holder.downloaded?.isVisible = downloadManager.containDownloadInfo(gi.gid)
            }
            TYPE_GRID -> {
                (holder.thumb as TileThumb).setThumbSize(gi.thumbWidth, gi.thumbHeight)
                gi.thumbUrl?.let { holder.thumb.load(getThumbKey(gi.gid), it, hardware = false) }
                if (Settings.thumbShowTitle) {
                    holder.title.text = EhUtils.getSuitableTitle(gi)
                    holder.title.isVisible = true
                    holder.rating.rating = gi.rating
                    holder.rating.isVisible = true
                    val showPages = gi.pages != 0 && Settings.showGalleryPages
                    holder.pages.text = if (showPages) "${gi.pages}P" else null
                    holder.pages.isVisible = showPages
                } else {
                    holder.title.text = null
                    holder.title.isVisible = false
                    holder.rating.isVisible = false
                    holder.pages.text = null
                    holder.pages.isVisible = false
                }
                val category: View = holder.category
                val color = EhUtils.getCategoryColor(gi.category)
                val drawable = category.background
                if (drawable is TriangleDrawable) {
                    drawable.setColor(color)
                } else {
                    category.background = TriangleDrawable(color)
                }
                holder.simpleLanguage.text = gi.simpleLanguage
            }
        }
        // Update transition name
        ViewCompat.setTransitionName(
            holder.thumb,
            TransitionNameFactory.getThumbTransitionName(gi.gid),
        )
    }

    @IntDef(TYPE_LIST, TYPE_GRID)
    @Retention(AnnotationRetention.SOURCE)
    annotation class Type

    companion object {
        const val TYPE_INVALID = -1
        const val TYPE_LIST = 0
        const val TYPE_GRID = 1
    }
}
