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

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.hippo.easyrecyclerview.EasyRecyclerView
import com.hippo.easyrecyclerview.LinearDividerItemDecoration
import com.hippo.ehviewer.R
import com.hippo.ehviewer.Settings
import com.hippo.ehviewer.UrlOpener
import com.hippo.ehviewer.client.EhUrl
import com.hippo.ehviewer.client.EhUtils
import com.hippo.ehviewer.client.data.GalleryDetail
import com.hippo.ehviewer.client.thumbUrl
import com.hippo.util.addTextToClipboard
import com.hippo.util.getParcelableCompat
import com.hippo.yorozuya.LayoutUtils
import rikka.core.res.resolveColor

class GalleryInfoScene : ToolbarScene() {
    private var entries: List<Pair<String, String?>> = emptyList()
    private var recyclerView: RecyclerView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            onInit()
        } else {
            onRestore(savedInstanceState)
        }
    }

    private fun handleArgs(args: Bundle?) {
        val detail = args?.getParcelableCompat<GalleryDetail>(KEY_GALLERY_DETAIL) ?: return
        entries = listOf(
            getString(R.string.header_key) to getString(R.string.header_value),
            getString(R.string.key_gid) to detail.gid.toString(),
            getString(R.string.key_token) to detail.token,
            getString(R.string.key_url) to EhUrl.getGalleryDetailUrl(detail.gid, detail.token),
            getString(R.string.key_title) to detail.title,
            getString(R.string.key_title_jpn) to detail.titleJpn,
            getString(R.string.key_thumb) to detail.thumbUrl,
            getString(R.string.key_category) to EhUtils.getCategory(detail.category),
            getString(R.string.key_uploader) to detail.uploader,
            getString(R.string.key_posted) to detail.posted,
            getString(R.string.key_parent) to detail.parent,
            getString(R.string.key_visible) to detail.visible,
            getString(R.string.key_language) to detail.language,
            getString(R.string.key_pages) to detail.pages.toString(),
            getString(R.string.key_size) to detail.size,
            getString(R.string.key_favorite_count) to detail.favoriteCount.toString(),
            getString(R.string.key_favorited) to detail.isFavorited.toString(),
            getString(R.string.key_favorite_name) to detail.favoriteName,
            getString(R.string.key_rating_count) to detail.ratingCount.toString(),
            getString(R.string.key_rating) to detail.rating.toString(),
            getString(R.string.key_torrents) to detail.torrentCount.toString(),
            getString(R.string.key_torrent_url) to detail.torrentUrl,
        )
    }

    private fun onInit() {
        handleArgs(arguments)
    }

    private fun onRestore(savedInstanceState: Bundle) {
        val keys = savedInstanceState.getStringArrayList(KEY_KEYS).orEmpty()
        val values = savedInstanceState.getStringArrayList(KEY_VALUES).orEmpty()
        entries = keys.zip(values)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList(KEY_KEYS, ArrayList(entries.map { it.first }))
        outState.putStringArrayList(KEY_VALUES, ArrayList(entries.map { it.second }))
    }

    override fun onCreateViewWithToolbar(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val view = inflater.inflate(R.layout.scene_gallery_info, container, false)
        val context = requireContext()
        val keylineMargin = context.resources.getDimensionPixelOffset(R.dimen.keyline_margin)
        recyclerView = view.findViewById<EasyRecyclerView>(R.id.recycler_view).apply {
            adapter = InfoAdapter()
            layoutManager = LinearLayoutManager(context, RecyclerView.VERTICAL, false)
            addItemDecoration(
                LinearDividerItemDecoration(
                    LinearDividerItemDecoration.VERTICAL,
                    theme.resolveColor(R.attr.dividerColor),
                    LayoutUtils.dpToPx(context, 1f),
                ).apply { setPadding(keylineMargin) },
            )
            clipToPadding = false
            setHasFixedSize(true)
        }
        return view
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setTitle(R.string.gallery_info)
        setNavigationIcon(R.drawable.v_arrow_left_dark_x24)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        recyclerView?.stopScroll()
        recyclerView = null
    }

    fun onItemClick(position: Int): Boolean {
        val context = context ?: return false
        if (position == 0) return false
        val value = entries[position].second
        if (position == INDEX_PARENT) {
            UrlOpener.openUrl(context, value, true)
        } else {
            requireActivity().addTextToClipboard(value, false)
            if (position == INDEX_URL) {
                // Save it to avoid detect the gallery
                Settings.putClipboardTextHashCode(value.hashCode())
            }
        }
        return true
    }

    override fun onNavigationClick() {
        onBackPressed()
    }

    private class InfoHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val key: TextView = itemView.findViewById(R.id.key)
        val value: TextView = itemView.findViewById(R.id.value)
    }

    private inner class InfoAdapter : RecyclerView.Adapter<InfoHolder>() {
        override fun getItemViewType(position: Int): Int = if (position == 0) TYPE_HEADER else TYPE_DATA

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): InfoHolder = InfoHolder(
            layoutInflater.inflate(
                if (viewType == TYPE_HEADER) R.layout.item_gallery_info_header else R.layout.item_gallery_info_data,
                parent,
                false,
            ),
        )

        override fun onBindViewHolder(holder: InfoHolder, position: Int) {
            val (key, value) = entries[position]
            holder.key.text = key
            holder.value.text = value
            holder.itemView.isEnabled = position != 0
            holder.itemView.setOnClickListener { onItemClick(position) }
        }

        override fun getItemCount(): Int = entries.size
    }

    companion object {
        const val KEY_GALLERY_DETAIL = "gallery_detail"
        const val KEY_KEYS = "keys"
        const val KEY_VALUES = "values"
        private const val INDEX_URL = 3
        private const val INDEX_PARENT = 10
        private const val TYPE_HEADER = 0
        private const val TYPE_DATA = 1
    }
}
