/*
 * Copyright 2015 Hippo Seven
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

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ObjectAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Bundle
import android.os.Parcelable
import android.text.Editable
import android.text.TextWatcher
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.Keep
import androidx.core.graphics.withSave
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.card.MaterialCardView
import com.hippo.easyrecyclerview.EasyRecyclerView
import com.hippo.easyrecyclerview.LinearDividerItemDecoration
import com.hippo.ehviewer.EhApplication.Companion.searchDatabase
import com.hippo.ehviewer.R
import com.hippo.ehviewer.Settings
import com.hippo.ehviewer.client.EhTagDatabase
import com.hippo.util.getParcelableCompat
import com.hippo.util.launchIO
import com.hippo.util.withUIContext
import com.hippo.view.ViewTransition
import com.hippo.yorozuya.AnimationUtils
import com.hippo.yorozuya.LayoutUtils
import com.hippo.yorozuya.MathUtils
import com.hippo.yorozuya.ViewUtils
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import rikka.core.res.resolveColor

class SearchBar(
    context: Context,
    attrs: AttributeSet? = null,
) : MaterialCardView(context, attrs),
    View.OnClickListener,
    TextView.OnEditorActionListener,
    TextWatcher,
    SearchEditText.SearchEditTextListener {
    private val rect = Rect()
    private var state = STATE_NORMAL
    private var width = 0
    private var height = 0
    private var progress = 0f
    private var menuButton: ImageView
    private var titleTextView: TextView
    private var actionButton: ImageView
    private var editText: SearchEditText
    private var listContainer: View
    private var listView: EasyRecyclerView
    private var listHeader: View
    private var viewTransition: ViewTransition
    private var suggestionAdapter: SuggestionAdapter
    private val suggestionList = mutableListOf<Suggestion>()
    private val suggestionLock = Mutex()
    private var allowEmptySearch = true
    private var inAnimation = false
    private var helper: Helper? = null
    private var suggestionProvider: SuggestionProvider? = null
    private var onStateChangeListener: OnStateChangeListener? = null
    private var updateSuggestionJob: Job? = null

    init {
        val inflater = LayoutInflater.from(context)
        inflater.inflate(R.layout.widget_search_bar, this)
        menuButton = ViewUtils.requireViewById(this, R.id.search_menu) as ImageView
        titleTextView = ViewUtils.requireViewById(this, R.id.search_title) as TextView
        actionButton = ViewUtils.requireViewById(this, R.id.search_action) as ImageView
        editText = ViewUtils.requireViewById(this, R.id.search_edit_text) as SearchEditText
        listContainer = ViewUtils.requireViewById(this, R.id.list_container)
        listView = ViewUtils.requireViewById(listContainer, R.id.search_bar_list) as EasyRecyclerView
        listHeader = ViewUtils.requireViewById(listContainer, R.id.list_header)
        viewTransition = ViewTransition(titleTextView, editText)

        menuButton.setOnClickListener(this)
        titleTextView.setOnClickListener(this)
        actionButton.setOnClickListener(this)
        editText.setSearchEditTextListener(this)
        editText.setOnEditorActionListener(this)
        editText.addTextChangedListener(this)

        // Get base height
        ViewUtils.measureView(
            this,
            LayoutParams.WRAP_CONTENT,
            LayoutParams.WRAP_CONTENT,
        )

        suggestionAdapter = SuggestionAdapter(inflater)
        listView.adapter = suggestionAdapter
        val decoration = LinearDividerItemDecoration(
            LinearDividerItemDecoration.VERTICAL,
            context.theme.resolveColor(R.attr.dividerColor),
            LayoutUtils.dpToPx(context, 1f),
        )
        decoration.setShowLastDivider(false)
        listView.addItemDecoration(decoration)
        listView.layoutManager = LinearLayoutManager(context)
    }

    private fun addListHeader() {
        listHeader.visibility = VISIBLE
    }

    private fun removeListHeader() {
        listHeader.visibility = GONE
    }

    @SuppressLint("NotifyDataSetChanged")
    @OptIn(DelicateCoroutinesApi::class)
    private fun updateSuggestions(scrollToTop: Boolean = true) {
        updateSuggestionJob?.cancel()
        updateSuggestionJob = launchIO {
            suggestionLock.withLock {
                val newList = mergedSuggestionFlow().toList()
                withUIContext {
                    suggestionList.clear()
                    suggestionList.addAll(newList)
                    if (suggestionList.isEmpty()) {
                        removeListHeader()
                    } else {
                        addListHeader()
                    }
                    suggestionAdapter.notifyDataSetChanged()
                }
            }
        }
        if (scrollToTop) {
            listView.scrollToPosition(0)
        }
    }

    private fun mergedSuggestionFlow(): Flow<Suggestion> = flow {
        val text = editText.text.toString()
        suggestionProvider?.run { providerSuggestions(text)?.forEach { emit(it) } }
        searchDatabase.getSuggestions(text, 128).forEach { emit(KeywordSuggestion(it!!)) }
        EhTagDatabase.takeIf { it.isInitialized() }?.run {
            if (text.isNotEmpty() && !text.endsWith(" ")) {
                val keyword = text.substringAfterLast(" ")
                val translate =
                    Settings.showTagTranslations && isTranslatable(context)
                arrayOf(TYPE_EQUAL, TYPE_START, TYPE_CONTAIN).forEach { type ->
                    suggestFlow(keyword, translate, type).collect {
                        emit(TagSuggestion(it.first, it.second))
                    }
                }
            }
        }
    }

    fun setAllowEmptySearch(allowEmptySearch: Boolean) {
        this.allowEmptySearch = allowEmptySearch
    }

    fun setEditTextHint(hint: CharSequence) {
        editText.hint = hint
    }

    fun setHelper(helper: Helper) {
        this.helper = helper
    }

    fun setOnStateChangeListener(listener: OnStateChangeListener) {
        this.onStateChangeListener = listener
    }

    fun setSuggestionProvider(suggestionProvider: SuggestionProvider) {
        this.suggestionProvider = suggestionProvider
    }

    fun setText(text: String) {
        editText.setText(text)
    }

    fun cursorToEnd() {
        editText.setSelection(editText.length())
    }

    fun setTitle(title: String) {
        titleTextView.text = title
    }

    fun setLeftDrawable(drawable: Drawable) {
        menuButton.setImageDrawable(drawable)
    }

    fun setRightDrawable(drawable: Drawable) {
        actionButton.setImageDrawable(drawable)
    }

    fun applySearch() {
        val query = editText.text.toString().replace(Regex("\\p{Cntrl}"), "").trim { it <= ' ' }
        if (!allowEmptySearch && query.isEmpty()) {
            return
        }
        // Put it into db
        searchDatabase.addQuery(query)
        // Callback
        helper?.onApplySearch(query)
    }

    override fun onClick(v: View) {
        if (v === titleTextView) {
            helper?.onClickTitle()
        } else if (v === menuButton) {
            helper?.onClickLeftIcon()
        } else if (v === actionButton) {
            helper?.onClickRightIcon()
        }
    }

    override fun onEditorAction(v: TextView, actionId: Int, event: KeyEvent?): Boolean {
        if (v === editText) {
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_NULL) {
                applySearch()
                return true
            }
        }
        return false
    }

    fun getState(): Int = state

    fun setState(state: Int, animation: Boolean = true) {
        if (this.state != state) {
            val oldState = this.state
            this.state = state
            when (oldState) {
                STATE_NORMAL -> {
                    viewTransition.showView(1, animation)
                    editText.requestFocus()
                    if (state == STATE_SEARCH_LIST) {
                        showImeAndSuggestionsList(animation)
                    }
                    onStateChangeListener?.onStateChange(this, state, oldState, animation)
                }
                STATE_SEARCH -> {
                    if (state == STATE_NORMAL) {
                        viewTransition.showView(0, animation)
                    } else if (state == STATE_SEARCH_LIST) {
                        showImeAndSuggestionsList(animation)
                    }
                    onStateChangeListener?.onStateChange(this, state, oldState, animation)
                }
                STATE_SEARCH_LIST -> {
                    hideImeAndSuggestionsList(animation)
                    if (state == STATE_NORMAL) {
                        viewTransition.showView(0, animation)
                    }
                    onStateChangeListener?.onStateChange(this, state, oldState, animation)
                }
            }
        }
    }

    @Keep
    private fun showImeAndSuggestionsList(animation: Boolean) {
        // Show ime
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.showSoftInput(editText, 0)
        // update suggestion for show suggestions list
        updateSuggestions()
        // Show suggestions list
        if (animation) {
            val oa = ObjectAnimator.ofFloat(this, "progress", 1f)
            oa.duration = ANIMATE_TIME
            oa.interpolator = AnimationUtils.fastSlowInterpolator
            oa.addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationStart(animation: Animator) {
                    listContainer.visibility = VISIBLE
                    inAnimation = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    inAnimation = false
                }
            })
            oa.setAutoCancel(true)
            oa.start()
        } else {
            listContainer.visibility = VISIBLE
            progress = 1f
        }
    }

    private fun hideImeAndSuggestionsList(animation: Boolean) {
        // Hide ime
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(windowToken, 0)
        // Hide suggestions list
        if (animation) {
            val oa = ObjectAnimator.ofFloat(this, "progress", 0f)
            oa.duration = ANIMATE_TIME
            oa.interpolator = AnimationUtils.slowFastInterpolator
            oa.addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationStart(animation: Animator) {
                    inAnimation = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    listContainer.visibility = GONE
                    inAnimation = false
                }
            })
            oa.setAutoCancel(true)
            oa.start()
        } else {
            progress = 0f
            listContainer.visibility = GONE
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (listContainer.isVisible && (!inAnimation || height == 0)) {
            width = right - left
            height = bottom - top
        }
    }

    override fun getProgress(): Float = progress

    @Keep
    override fun setProgress(progress: Float) {
        this.progress = progress
        invalidate()
    }

    fun getEditText(): SearchEditText = editText

    override fun draw(canvas: Canvas) {
        if (inAnimation && height != 0) {
            canvas.withSave {
                val bottom = MathUtils.lerp(measuredHeight, height, progress)
                rect.set(0, 0, width, bottom)
                setClipBounds(rect)
                canvas.clipRect(rect)
                super.draw(canvas)
            }
        } else {
            clipBounds = null
            super.draw(canvas)
        }
    }

    override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {
        // Empty
    }

    override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {
        // Empty
    }

    override fun afterTextChanged(s: Editable) {
        updateSuggestions()
    }

    override fun onClick() {
        helper?.onSearchEditTextClick()
    }

    override fun onBackPressed() {
        helper?.onSearchEditTextBackPressed()
    }

    override fun onReceiveContent(uri: Uri?) {
        helper?.onReceiveContent(uri)
    }

    override fun onSaveInstanceState(): Parcelable {
        val state = Bundle()
        state.putParcelable(STATE_KEY_SUPER, super.onSaveInstanceState())
        state.putInt(STATE_KEY_STATE, this.state)
        return state
    }

    override fun onRestoreInstanceState(state: Parcelable) {
        if (state is Bundle) {
            super.onRestoreInstanceState(state.getParcelableCompat(STATE_KEY_SUPER))
            setState(state.getInt(STATE_KEY_STATE), false)
        }
    }

    private fun wrapTagKeyword(keyword: String): String = if (keyword.endsWith(':')) {
        keyword
    } else if (keyword.contains(" ")) {
        val tag = keyword.substringAfter(':')
        val prefix = keyword.dropLast(tag.length)
        "$prefix\"$tag$\" "
    } else {
        "$keyword$ "
    }

    interface Helper {
        fun onClickTitle()
        fun onClickLeftIcon()
        fun onClickRightIcon()
        fun onSearchEditTextClick()
        fun onApplySearch(query: String)
        fun onSearchEditTextBackPressed()
        fun onReceiveContent(uri: Uri?)
    }

    interface OnStateChangeListener {
        fun onStateChange(searchBar: SearchBar, newState: Int, oldState: Int, animation: Boolean)
    }

    interface SuggestionProvider {
        fun providerSuggestions(text: String): List<Suggestion>?
    }

    abstract class Suggestion {
        abstract fun getText(textView: TextView): CharSequence?
        abstract fun onClick()
        open fun onLongClick(): Boolean = false
    }

    private class SuggestionHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val text1: TextView = itemView.findViewById(android.R.id.text1)
        val text2: TextView = itemView.findViewById(android.R.id.text2)
    }

    private inner class SuggestionAdapter(
        private val inflater: LayoutInflater,
    ) : RecyclerView.Adapter<SuggestionHolder>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SuggestionHolder = SuggestionHolder(inflater.inflate(R.layout.item_simple_list_2, parent, false))

        override fun onBindViewHolder(holder: SuggestionHolder, position: Int) {
            val suggestion = suggestionList.getOrNull(position) ?: return
            val text1 = suggestion.getText(holder.text1)
            val text2 = suggestion.getText(holder.text2)
            holder.text1.text = text1
            if (text2 == null) {
                holder.text2.visibility = GONE
                holder.text2.text = ""
            } else {
                holder.text2.visibility = VISIBLE
                holder.text2.text = text2
            }

            holder.itemView.setOnClickListener {
                val pos = holder.bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) {
                    suggestionList.getOrNull(pos)?.onClick()
                }
            }
            holder.itemView.setOnLongClickListener {
                val pos = holder.bindingAdapterPosition
                suggestionList.getOrNull(pos)?.onLongClick() ?: false
            }
        }

        override fun getItemId(position: Int): Long = position.toLong()

        override fun getItemCount(): Int = suggestionList.size
    }

    inner class TagSuggestion(
        private var hint: String?,
        private var keyword: String,
    ) : Suggestion() {
        override fun getText(textView: TextView): CharSequence? = if (textView.id == android.R.id.text1) {
            keyword
        } else {
            hint
        }

        override fun onClick() {
            val editable = editText.text as Editable
            val keywords = editable.toString().substringBeforeLast(" ", "")
            val keyword = wrapTagKeyword(keyword)
            val newKeywords = if (keywords.isNotEmpty()) "$keywords $keyword" else keyword
            editText.setText(newKeywords)
            editText.setSelection(newKeywords.length)
        }
    }

    inner class KeywordSuggestion(
        private val keyword: String,
    ) : Suggestion() {
        override fun getText(textView: TextView): CharSequence? = if (textView.id == android.R.id.text1) {
            keyword
        } else {
            null
        }

        override fun onClick() {
            editText.setText(keyword)
            editText.setSelection(editText.length())
        }

        override fun onLongClick(): Boolean {
            searchDatabase.deleteQuery(keyword)
            updateSuggestions(false)
            return true
        }
    }

    companion object {
        const val STATE_NORMAL = 0
        const val STATE_SEARCH = 1
        const val STATE_SEARCH_LIST = 2
        private const val STATE_KEY_SUPER = "super"
        private const val STATE_KEY_STATE = "state"
        private const val ANIMATE_TIME = 300L
    }
}
