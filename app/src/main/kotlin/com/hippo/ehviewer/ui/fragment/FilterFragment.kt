/*
 * Copyright 2022 Moedog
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
package com.hippo.ehviewer.ui.fragment

import android.annotation.SuppressLint
import android.content.DialogInterface
import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.Spinner
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.core.view.MenuProvider
import androidx.recyclerview.widget.DefaultItemAnimator
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.android.material.textfield.TextInputLayout
import com.hippo.easyrecyclerview.EasyRecyclerView
import com.hippo.easyrecyclerview.LinearDividerItemDecoration
import com.hippo.ehviewer.R
import com.hippo.ehviewer.Settings
import com.hippo.ehviewer.client.EhFilter
import com.hippo.ehviewer.dao.Filter
import com.hippo.view.ViewTransition
import com.hippo.yorozuya.LayoutUtils
import rikka.core.res.resolveColor

class FilterFragment : BaseFragment() {
    private var viewTransition: ViewTransition? = null
    private val adapter = FilterAdapter()
    private val filterList = FilterList()
    private val menuProvider = object : MenuProvider {
        override fun onCreateMenu(menu: Menu, menuInflater: MenuInflater) {
            menuInflater.inflate(R.menu.activity_filter, menu)
        }

        override fun onMenuItemSelected(menuItem: MenuItem): Boolean {
            if (menuItem.itemId == R.id.action_tip) {
                showTipDialog()
                return true
            }
            return false
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val view = inflater.inflate(R.layout.activity_filter, container, false)
        val recyclerView = view.findViewById<EasyRecyclerView>(R.id.recycler_view)
        val tip = view.findViewById<TextView>(R.id.tip)
        viewTransition = ViewTransition(recyclerView, tip)
        val fab = view.findViewById<FloatingActionButton>(R.id.fab)
        ContextCompat.getDrawable(requireActivity(), R.drawable.big_filter)?.let { drawable ->
            drawable.setBounds(0, 0, drawable.intrinsicWidth, drawable.intrinsicHeight)
            tip.setCompoundDrawables(null, drawable, null, null)
        }
        adapter.setHasStableIds(true)
        recyclerView.apply {
            adapter = this@FilterFragment.adapter
            clipToPadding = false
            clipChildren = false
            addItemDecoration(
                LinearDividerItemDecoration(
                    LinearDividerItemDecoration.VERTICAL,
                    requireActivity().theme.resolveColor(R.attr.dividerColor),
                    LayoutUtils.dpToPx(requireActivity(), 1f),
                ).apply { setShowLastDivider(true) },
            )
            layoutManager = LinearLayoutManager(requireContext())
            setHasFixedSize(true)
            (itemAnimator as? DefaultItemAnimator)?.supportsChangeAnimations = false
        }
        fab.setOnClickListener { showAddFilterDialog() }
        return view
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        updateView(false)
        requireActivity().addMenuProvider(menuProvider)
    }

    private fun updateView(animation: Boolean) {
        viewTransition?.showView(if (filterList.size == 0) 1 else 0, animation)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        viewTransition = null
        requireActivity().removeMenuProvider(menuProvider)
    }

    private fun showTipDialog() {
        AlertDialog.Builder(requireActivity())
            .setTitle(R.string.filter)
            .setMessage(R.string.filter_tip)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun showAddFilterDialog() {
        val dialog = AlertDialog.Builder(requireActivity())
            .setTitle(R.string.add_filter)
            .setView(R.layout.dialog_add_filter)
            .setPositiveButton(R.string.add, null)
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        AddFilterDialogHelper(dialog)
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun showDeleteFilterDialog(filter: Filter) {
        AlertDialog.Builder(requireActivity())
            .setMessage(getString(R.string.delete_filter, filter.text))
            .setPositiveButton(R.string.delete) { _, which ->
                if (which != DialogInterface.BUTTON_POSITIVE) return@setPositiveButton
                filterList.delete(filter)
                adapter.notifyDataSetChanged()
                updateView(true)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    override val fragmentTitle: Int
        get() = R.string.filter

    private class FilterHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val checkbox: MaterialCheckBox? = itemView.findViewById(R.id.checkbox)
        val text: TextView? = itemView.findViewById(R.id.text)
        val delete: ImageView? = itemView.findViewById(R.id.delete)
    }

    private inner class AddFilterDialogHelper(private val dialog: AlertDialog) {
        private val spinner: Spinner = requireNotNull(dialog.findViewById(R.id.spinner))
        private val inputLayout: TextInputLayout = requireNotNull(dialog.findViewById(R.id.text_input_layout))
        private val editText: EditText = requireNotNull(inputLayout.editText)

        init {
            dialog.getButton(DialogInterface.BUTTON_POSITIVE)?.setOnClickListener { onAddClick() }
        }

        @SuppressLint("NotifyDataSetChanged")
        private fun onAddClick() {
            val text = editText.text.toString().trim()
            if (text.isEmpty()) {
                inputLayout.error = getString(R.string.text_is_empty)
                return
            }
            inputLayout.error = null
            val filter = Filter().apply {
                mode = spinner.selectedItemPosition
                this.text = text
            }
            if (!filterList.add(filter)) {
                inputLayout.error = getString(R.string.label_text_exist)
                return
            }
            inputLayout.error = null
            adapter.notifyDataSetChanged()
            updateView(true)
            dialog.dismiss()
        }
    }

    private inner class FilterAdapter : RecyclerView.Adapter<FilterHolder>() {
        override fun getItemViewType(position: Int): Int = if (filterList[position].mode == MODE_HEADER) TYPE_HEADER else TYPE_ITEM

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): FilterHolder {
            val layoutId = when (viewType) {
                TYPE_HEADER -> R.layout.item_filter_header
                else -> R.layout.item_filter
            }
            return FilterHolder(layoutInflater.inflate(layoutId, parent, false))
        }

        override fun onBindViewHolder(holder: FilterHolder, position: Int) {
            val filter = filterList[position]
            if (filter.mode == MODE_HEADER) {
                holder.text?.text = filter.text
            } else {
                holder.checkbox?.apply {
                    text = if (Settings.showTagTranslations) EhFilter.applyTranslation(filter) else filter.text
                    isChecked = filter.enable == true
                }
                holder.itemView.setOnClickListener {
                    filterList.trigger(filter)
                    // for updating delete line on filter text
                    adapter.notifyItemChanged(position)
                }
                holder.delete?.setOnClickListener { showDeleteFilterDialog(filter) }
            }
        }

        override fun getItemCount(): Int = filterList.size

        override fun getItemId(position: Int): Long {
            val filter = filterList[position]
            val base = (filter.text.hashCode() shr filter.mode).toLong()
            return filter.id?.let { base + it } ?: base
        }
    }

    private inner class FilterSection(
        @param:StringRes private val titleRes: Int,
        val list: List<Filter>,
    ) {
        val header: Filter by lazy {
            Filter().apply {
                mode = MODE_HEADER
                text = getString(titleRes)
            }
        }
    }

    private inner class FilterList {
        private val ehFilter = EhFilter
        private val sections = listOf(
            FilterSection(R.string.filter_title, ehFilter.titleFilterList),
            FilterSection(R.string.filter_uploader, ehFilter.uploaderFilterList),
            FilterSection(R.string.filter_tag, ehFilter.tagFilterList),
            FilterSection(R.string.filter_tag_namespace, ehFilter.tagNamespaceFilterList),
            FilterSection(R.string.filter_commenter, ehFilter.commenterFilterList),
            FilterSection(R.string.filter_comment, ehFilter.commentFilterList),
        )

        val size: Int
            get() = sections.sumOf { if (it.list.isEmpty()) 0 else it.list.size + 1 }

        operator fun get(index: Int): Filter {
            var remaining = index
            for (section in sections) {
                val listSize = section.list.size
                if (listSize == 0) continue
                return when {
                    remaining == 0 -> section.header
                    remaining <= listSize -> section.list[remaining - 1]
                    else -> {
                        remaining -= listSize + 1
                        continue
                    }
                }
            }
            throw IndexOutOfBoundsException("Index: $index")
        }

        fun add(filter: Filter): Boolean = ehFilter.addFilter(filter)

        fun delete(filter: Filter) {
            ehFilter.deleteFilter(filter)
        }

        fun trigger(filter: Filter) {
            ehFilter.triggerFilter(filter)
        }
    }

    companion object {
        private const val MODE_HEADER = -1
        private const val TYPE_ITEM = 0
        private const val TYPE_HEADER = 1
    }
}
