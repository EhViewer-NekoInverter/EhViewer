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
package com.hippo.widget

import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.os.Parcelable
import android.util.AttributeSet
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout.OnRefreshListener
import com.google.android.material.progressindicator.CircularProgressIndicator
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.hippo.easyrecyclerview.EasyRecyclerView
import com.hippo.easyrecyclerview.FastScroller
import com.hippo.easyrecyclerview.HandlerDrawable
import com.hippo.easyrecyclerview.LayoutManagerUtils
import com.hippo.easyrecyclerview.LayoutManagerUtils.OnScrollToPositionListener
import com.hippo.ehviewer.EhApplication
import com.hippo.ehviewer.R
import com.hippo.ehviewer.client.EhUrl
import com.hippo.ehviewer.client.exception.CloudflareBypassException
import com.hippo.ehviewer.ui.WebViewActivity
import com.hippo.util.ExceptionUtils
import com.hippo.util.getParcelableCompat
import com.hippo.view.ViewTransition
import com.hippo.view.ViewTransition.OnShowViewListener
import com.hippo.yorozuya.IntIdGenerator
import com.hippo.yorozuya.LayoutUtils
import com.hippo.yorozuya.collect.IntList
import rikka.core.res.resolveColor

class ContentLayout(
    context: Context,
    attrs: AttributeSet? = null,
) : FrameLayout(context, attrs) {
    private lateinit var contentHelper: ContentHelper<*>
    private val progressView: CircularProgressIndicator
    private val tipView: TextView
    private val contentView: ViewGroup
    private val refreshLayout: SwipeRefreshLayout
    private val bottomProgress: LinearProgressIndicator
    val recyclerView: EasyRecyclerView
    val fastScroller: FastScroller
    private val recyclerViewOriginBottom: Int
    private val fastScrollerOriginBottom: Int

    init {
        (context as Activity).layoutInflater.inflate(R.layout.widget_content_layout, this)
        clipChildren = false
        clipToPadding = false
        progressView = findViewById(R.id.progress)
        tipView = findViewById(R.id.tip)
        contentView = findViewById(R.id.content_view)
        refreshLayout = contentView.findViewById(R.id.refresh_layout)
        bottomProgress = contentView.findViewById(R.id.bottom_progress)
        fastScroller = contentView.findViewById(R.id.fast_scroller)
        recyclerView = refreshLayout.findViewById(R.id.recycler_view)
        fastScroller.attachToRecyclerView(recyclerView)
        val drawable = HandlerDrawable()
        drawable.setColor(context.theme.resolveColor(R.attr.widgetColorThemeAccent))
        fastScroller.setHandlerDrawable(drawable)
        refreshLayout.setColorSchemeResources(
            R.color.loading_indicator_red,
            R.color.loading_indicator_purple,
            R.color.loading_indicator_blue,
            R.color.loading_indicator_cyan,
            R.color.loading_indicator_green,
            R.color.loading_indicator_yellow,
        )
        bottomProgress.setIndicatorColor(
            context.getColor(R.color.loading_indicator_red),
            context.getColor(R.color.loading_indicator_blue),
            context.getColor(R.color.loading_indicator_green),
            context.getColor(R.color.loading_indicator_orange),
        )
        bottomProgress.indeterminateAnimationType = LinearProgressIndicator.INDETERMINATE_ANIMATION_TYPE_CONTIGUOUS
        recyclerViewOriginBottom = recyclerView.paddingBottom
        fastScrollerOriginBottom = fastScroller.paddingBottom
    }

    fun setHelper(helper: ContentHelper<*>) {
        contentHelper = helper
        helper.init(this)
    }

    fun hideFastScroll() {
        fastScroller.detachFromRecyclerView()
    }

    override fun setPadding(left: Int, top: Int, right: Int, bottom: Int) {
        super.setPadding(left, top, right, 0)
        setFitPaddingBottom(bottom)
    }

    fun setFitPaddingTop(fitPaddingTop: Int) {
        // RefreshLayout
        refreshLayout.setProgressViewOffset(
            true,
            0,
            fitPaddingTop + LayoutUtils.dpToPx(context, 32f),
        ) // TODO
    }

    private fun setFitPaddingBottom(fitPaddingBottom: Int) {
        // RecyclerView
        recyclerView.setPadding(
            recyclerView.paddingLeft,
            recyclerView.paddingTop,
            recyclerView.paddingRight,
            recyclerViewOriginBottom + fitPaddingBottom,
        )
        tipView.setPadding(
            tipView.paddingLeft,
            tipView.paddingTop,
            tipView.paddingRight,
            fitPaddingBottom,
        )
        progressView.setPadding(
            progressView.paddingLeft,
            progressView.paddingTop,
            progressView.paddingRight,
            fitPaddingBottom,
        )
        fastScroller.setPadding(
            fastScroller.paddingLeft,
            fastScroller.paddingTop,
            fastScroller.paddingRight,
            fastScrollerOriginBottom + fitPaddingBottom,
        )
        if (fitPaddingBottom > LayoutUtils.dpToPx(context, 16f)) {
            bottomProgress.setPadding(0, 0, 0, fitPaddingBottom)
        } else {
            bottomProgress.setPadding(0, 0, 0, 0)
        }
    }

    override fun onSaveInstanceState(): Parcelable = contentHelper.saveInstanceState(super.onSaveInstanceState())

    override fun onRestoreInstanceState(state: Parcelable) {
        super.onRestoreInstanceState(contentHelper.restoreInstanceState(state))
    }

    abstract class ContentHelper<E : Parcelable?> : OnShowViewListener {
        /**
         * Generate task id
         */
        private val idGenerator = IntIdGenerator()
        private val onScrollToPositionListener =
            OnScrollToPositionListener { position: Int -> onScrollToPosition(position) }
        protected var prev: String? = null
        protected var next: String? = null
        private lateinit var tipView: TextView
        private lateinit var refreshLayout: SwipeRefreshLayout
        private lateinit var bottomProgress: LinearProgressIndicator
        private lateinit var recyclerView: EasyRecyclerView
        private lateinit var viewTransition: ViewTransition
        private val layoutManager: RecyclerView.LayoutManager
            get() = checkNotNull(recyclerView.layoutManager)

        /**
         * Store data
         */
        private var items = ArrayList<E>()

        /**
         * Store the page divider index
         *
         *
         * For example, the data contain page 3, page 4, page 5,
         * page 3 size is 7, page 4 size is 8, page 5 size is 9,
         * so `pageDivider` contain 7, 15, 24.
         */
        private var pageDivider: IntList = IntList()

        /**
         * The first page in `data`
         */
        private var startPage = 0

        /**
         * The last page + 1 in `data`
         */
        private var endPage = 0

        /**
         * The available page count.
         */
        var pages = 0
            private set
        private var nextPage = 0
        private var currentTaskId = 0
        private var currentTaskType = 0
        private var currentTaskPage = 0
        private val onRefreshListener = OnRefreshListener {
            if (prev != null || startPage > 0) {
                currentTaskId = idGenerator.nextId()
                currentTaskType = TYPE_PRE_PAGE_KEEP_POS
                currentTaskPage = startPage - 1
                getPageData(currentTaskId, currentTaskType, currentTaskPage, prev, false)
            } else {
                doRefresh()
            }
        }
        private var nextPageScrollSize = 0
        private var emptyString = "No hint"
        private val onScrollListener: RecyclerView.OnScrollListener =
            object : RecyclerView.OnScrollListener() {
                override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                    if (!refreshLayout.isRefreshing && !recyclerView.canScrollVertically(1)) {
                        if (next != null || endPage < pages) {
                            bottomProgress.show()
                            // Get next page
                            // Fill pages before NextPage with empty list
                            while (nextPage > endPage && endPage < pages) {
                                currentTaskId = idGenerator.nextId()
                                currentTaskType = TYPE_NEXT_PAGE_KEEP_POS
                                currentTaskPage = endPage
                                onGetPageData(
                                    currentTaskId,
                                    pages,
                                    nextPage,
                                    null,
                                    null,
                                    emptyList(),
                                )
                            }
                            currentTaskId = idGenerator.nextId()
                            currentTaskType = TYPE_NEXT_PAGE_KEEP_POS
                            currentTaskPage = endPage
                            getPageData(
                                currentTaskId,
                                currentTaskType,
                                currentTaskPage,
                                next,
                                true,
                            )
                        } else if (startPage > 0 && endPage == pages) {
                            bottomProgress.show()
                            // Refresh last page
                            currentTaskId = idGenerator.nextId()
                            currentTaskType = TYPE_REFRESH_PAGE
                            currentTaskPage = endPage - 1
                            getPageData(
                                currentTaskId,
                                currentTaskType,
                                currentTaskPage,
                                null,
                                true,
                            )
                        }
                    }
                }
            }
        private var savedDataId = IntIdGenerator.INVALID_ID
        fun init(contentLayout: ContentLayout) {
            nextPageScrollSize = LayoutUtils.dpToPx(contentLayout.context, 48f)
            val progressView = contentLayout.progressView
            tipView = contentLayout.tipView
            val contentView = contentLayout.contentView
            refreshLayout = contentLayout.refreshLayout
            bottomProgress = contentLayout.bottomProgress
            recyclerView = contentLayout.recyclerView
            val drawable = checkNotNull(ContextCompat.getDrawable(context, R.drawable.big_sad_pandroid))
            drawable.setBounds(0, 0, drawable.intrinsicWidth, drawable.intrinsicHeight)
            tipView.setCompoundDrawables(null, drawable, null, null)
            viewTransition = ViewTransition(contentView, progressView, tipView)
            viewTransition.setOnShowViewListener(this)
            recyclerView.addOnScrollListener(onScrollListener)
            refreshLayout.setOnRefreshListener(onRefreshListener)
            tipView.setOnClickListener { refresh() }
        }

        /**
         * Call [.onGetPageData] when get data
         *
         * @param taskId task id
         * @param page   the page to get
         * @param index  the index to get
         * @param isNext the index is next or prev
         */
        protected abstract fun getPageData(
            taskId: Int,
            type: Int,
            page: Int,
            index: String?,
            isNext: Boolean,
        )

        protected abstract val context: Context
        protected abstract fun notifyDataSetChanged()
        protected abstract fun notifyItemRangeInserted(positionStart: Int, itemCount: Int)
        protected open fun onScrollToPosition(position: Int) {}
        override fun onShowView(hiddenView: View, shownView: View) {}
        val shownViewIndex: Int
            get() = viewTransition.shownViewIndex

        fun setRefreshLayoutEnable(enable: Boolean) {
            refreshLayout.isEnabled = enable
        }

        fun setEnable(enable: Boolean) {
            refreshLayout.isEnabled = enable
        }

        fun setEmptyString(str: String) {
            emptyString = str
        }

        val data: List<E>
            get() = items

        fun dataAt(location: Int): E? = if (location in items.indices) {
            items[location]
        } else {
            null
        }

        val firstVisibleItem: E?
            get() = dataAt(LayoutManagerUtils.getFirstVisibleItemPosition(layoutManager))

        val size: Int
            get() = items.size

        fun isCurrentTask(taskId: Int): Boolean = currentTaskId == taskId

        protected abstract fun isDuplicate(d1: E, d2: E): Boolean
        private fun removeDuplicateData(data: List<E>, start: Int, end: Int) {
            val slicedData = items.slice(start.coerceAtLeast(0) until end.coerceAtMost(items.size))
            items.dropWhile { d1 ->
                slicedData.any { d2 ->
                    isDuplicate(d1, d2)
                }
            }
        }

        protected open fun onAddData(data: List<E>) {}
        protected open fun onRemoveData(data: List<E>) {}
        protected open fun onClearData() {}
        fun onGetPageData(
            taskId: Int,
            pages: Int,
            nextPage: Int,
            prev: String?,
            next: String?,
            data: List<E>,
        ) {
            if (currentTaskId == taskId) {
                val dataSize: Int
                when (currentTaskType) {
                    TYPE_REFRESH -> {
                        startPage = 0
                        endPage = 1
                        this.pages = pages
                        this.nextPage = nextPage
                        this.prev = prev
                        this.next = next
                        pageDivider.clear()
                        pageDivider.add(data.size)
                        if (data.isEmpty()) {
                            items.clear()
                            onClearData()
                            notifyDataSetChanged()

                            // Not found
                            // Ui change, show empty string
                            refreshLayout.isRefreshing = false
                            bottomProgress.hide()
                            showEmptyString()
                        } else {
                            items.clear()
                            onClearData()
                            items.addAll(data)
                            onAddData(data)
                            notifyDataSetChanged()

                            // Ui change, show content
                            refreshLayout.isRefreshing = false
                            bottomProgress.hide()
                            showContent()

                            // RecyclerView scroll
                            if (recyclerView.isAttachedToWindow) {
                                recyclerView.stopScroll()
                                LayoutManagerUtils.scrollToPositionWithOffset(
                                    layoutManager,
                                    0,
                                    0,
                                )
                                onScrollToPosition(0)
                            }
                        }
                    }
                    TYPE_PRE_PAGE, TYPE_PRE_PAGE_KEEP_POS -> {
                        removeDuplicateData(data, 0, CHECK_DUPLICATE_RANGE)
                        dataSize = data.size
                        var i = 0
                        val n = pageDivider.size
                        while (i < n) {
                            pageDivider[i] = pageDivider[i] + dataSize
                            i++
                        }
                        pageDivider.add(0, dataSize)
                        startPage--
                        this.pages = pages.coerceAtLeast(endPage)
                        this.prev = prev
                        // assert startPage >= 0
                        if (items.isEmpty()) {
                            // OK, that's all
                            if (data.isEmpty()) {
                                // Ui change, show empty string
                                refreshLayout.isRefreshing = false
                                bottomProgress.hide()
                                showEmptyString()
                            } else {
                                // Ui change, show content
                                refreshLayout.isRefreshing = false
                                bottomProgress.hide()
                                showContent()
                                if (currentTaskType == TYPE_PRE_PAGE && recyclerView.isAttachedToWindow) {
                                    // RecyclerView scroll, to top
                                    recyclerView.stopScroll()
                                    LayoutManagerUtils.scrollToPositionWithOffset(
                                        layoutManager,
                                        0,
                                        0,
                                    )
                                    onScrollToPosition(0)
                                }
                            }
                        } else {
                            items.addAll(0, data)
                            onAddData(data)
                            notifyItemRangeInserted(0, data.size)

                            // Ui change, show content
                            refreshLayout.isRefreshing = false
                            bottomProgress.hide()
                            showContent()
                            if (recyclerView.isAttachedToWindow) {
                                // RecyclerView scroll
                                if (currentTaskType == TYPE_PRE_PAGE_KEEP_POS) {
                                    recyclerView.stopScroll()
                                    LayoutManagerUtils.scrollToPositionProperly(
                                        layoutManager,
                                        context,
                                        dataSize - 1,
                                        onScrollToPositionListener,
                                    )
                                } else {
                                    recyclerView.stopScroll()
                                    LayoutManagerUtils.scrollToPositionWithOffset(
                                        layoutManager,
                                        0,
                                        0,
                                    )
                                    onScrollToPosition(0)
                                }
                            }
                        }
                    }
                    TYPE_NEXT_PAGE, TYPE_NEXT_PAGE_KEEP_POS -> {
                        removeDuplicateData(data, items.size - CHECK_DUPLICATE_RANGE, items.size)
                        dataSize = data.size
                        val oldDataSize = items.size
                        pageDivider.add(oldDataSize + dataSize)
                        endPage++
                        this.nextPage = nextPage
                        this.pages = pages.coerceAtLeast(endPage)
                        this.next = next
                        if (items.isEmpty()) {
                            // OK, that's all
                            if (data.isEmpty()) {
                                // Ui change, show empty string
                                refreshLayout.isRefreshing = false
                                bottomProgress.hide()
                                showEmptyString()
                            } else {
                                // Ui change, show content
                                refreshLayout.isRefreshing = false
                                bottomProgress.hide()
                                showContent()
                                if (currentTaskType == TYPE_NEXT_PAGE && recyclerView.isAttachedToWindow) {
                                    // RecyclerView scroll
                                    recyclerView.stopScroll()
                                    LayoutManagerUtils.scrollToPositionWithOffset(
                                        layoutManager,
                                        oldDataSize,
                                        0,
                                    )
                                    onScrollToPosition(oldDataSize)
                                }
                            }
                        } else {
                            items.addAll(data)
                            onAddData(data)
                            notifyItemRangeInserted(oldDataSize, dataSize)

                            // Ui change, show content
                            refreshLayout.isRefreshing = false
                            bottomProgress.hide()
                            showContent()
                            if (recyclerView.isAttachedToWindow) {
                                if (currentTaskType == TYPE_NEXT_PAGE_KEEP_POS) {
                                    recyclerView.stopScroll()
                                    recyclerView.smoothScrollBy(0, nextPageScrollSize)
                                } else {
                                    recyclerView.stopScroll()
                                    LayoutManagerUtils.scrollToPositionWithOffset(
                                        layoutManager,
                                        oldDataSize,
                                        0,
                                    )
                                    onScrollToPosition(oldDataSize)
                                }
                            }
                        }
                    }
                    TYPE_SOMEWHERE -> {
                        startPage = currentTaskPage
                        endPage = currentTaskPage + 1
                        this.nextPage = nextPage
                        this.pages = pages
                        this.prev = prev
                        this.next = next
                        pageDivider.clear()
                        pageDivider.add(data.size)
                        if (data.isEmpty()) {
                            items.clear()
                            onClearData()
                            notifyDataSetChanged()

                            // Not found
                            // Ui change, show empty string
                            refreshLayout.isRefreshing = false
                            bottomProgress.hide()
                            showEmptyString()
                        } else {
                            items.clear()
                            onClearData()
                            items.addAll(data)
                            onAddData(data)
                            notifyDataSetChanged()

                            // Ui change, show content
                            refreshLayout.isRefreshing = false
                            bottomProgress.hide()
                            showContent()
                            if (recyclerView.isAttachedToWindow) {
                                // RecyclerView scroll
                                recyclerView.stopScroll()
                                LayoutManagerUtils.scrollToPositionWithOffset(
                                    layoutManager,
                                    0,
                                    0,
                                )
                                onScrollToPosition(0)
                            }
                        }
                    }
                    TYPE_REFRESH_PAGE -> {
                        if (currentTaskPage < startPage || currentTaskPage >= endPage) {
                            Log.e(
                                TAG,
                                "TYPE_REFRESH_PAGE, but currentTaskPage = " + currentTaskPage +
                                    ", startPage = " + startPage + ", endPage = " + endPage,
                            )
                            return
                        }
                        if (currentTaskPage == endPage - 1) {
                            this.nextPage = nextPage
                        }
                        this.pages = pages.coerceAtLeast(endPage)
                        val oldIndexStart =
                            if (currentTaskPage == startPage) 0 else pageDivider[currentTaskPage - startPage - 1]
                        val oldIndexEnd = pageDivider[currentTaskPage - startPage]
                        val toRemove = items.subList(oldIndexStart, oldIndexEnd)
                        onRemoveData(toRemove)
                        toRemove.clear()
                        removeDuplicateData(
                            data,
                            oldIndexStart - CHECK_DUPLICATE_RANGE,
                            oldIndexStart + CHECK_DUPLICATE_RANGE,
                        )
                        val newIndexEnd = oldIndexStart + data.size
                        items.addAll(oldIndexStart, data)
                        onAddData(data)
                        notifyDataSetChanged()
                        var i = currentTaskPage - startPage
                        val n = pageDivider.size
                        while (i < n) {
                            pageDivider[i] = pageDivider[i] - oldIndexEnd + newIndexEnd
                            i++
                        }
                        if (items.isEmpty()) {
                            // Ui change, show empty string
                            refreshLayout.isRefreshing = false
                            bottomProgress.hide()
                            showEmptyString()
                        } else {
                            // Ui change, show content
                            refreshLayout.isRefreshing = false
                            bottomProgress.hide()
                            showContent()

                            // RecyclerView scroll
                            if (newIndexEnd > oldIndexEnd && newIndexEnd > 0 && recyclerView.isAttachedToWindow) {
                                recyclerView.stopScroll()
                                LayoutManagerUtils.scrollToPositionWithOffset(
                                    layoutManager,
                                    newIndexEnd - 1,
                                    0,
                                )
                                onScrollToPosition(newIndexEnd - 1)
                            }
                        }
                    }
                }
            }
        }

        fun onGetException(taskId: Int, e: Exception?) {
            if (currentTaskId == taskId) {
                refreshLayout.isRefreshing = false
                bottomProgress.hide()
                val readableError = ExceptionUtils.getReadableString(e)
                if (viewTransition.shownViewIndex == 0) {
                    Toast.makeText(context, readableError, Toast.LENGTH_SHORT).show()
                } else {
                    showText(readableError)
                }
                if (e?.cause is CloudflareBypassException) {
                    val dialog = AlertDialog.Builder(context)
                        .setTitle(R.string.cloudflare_bypass_failed)
                        .setMessage(R.string.open_in_webview)
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(android.R.string.ok) { _, _ ->
                            context.startActivity(WebViewActivity.newIntent(context, EhUrl.host))
                        }
                    dialog.show()
                }
            }
        }

        private fun showContent() {
            viewTransition.showView(0)
        }

        private val isContentShowing: Boolean
            get() = viewTransition.shownViewIndex == 0

        fun showProgressBar(animation: Boolean = true) {
            viewTransition.showView(1, animation)
        }

        private fun showText(text: CharSequence?) {
            tipView.text = text
            viewTransition.showView(2)
        }

        private fun showEmptyString() {
            showText(emptyString)
        }

        private fun doRefresh() {
            currentTaskId = idGenerator.nextId()
            currentTaskType = TYPE_REFRESH
            currentTaskPage = 0
            getPageData(currentTaskId, currentTaskType, currentTaskPage, null, true)
        }

        /**
         * Like [.refresh], but no animation when show progress bar
         */
        fun firstRefresh() {
            showProgressBar(false)
            doRefresh()
        }

        /**
         * Show progress bar first, than do refresh
         */
        fun refresh() {
            showProgressBar()
            doRefresh()
        }

        private fun cancelCurrentTask() {
            currentTaskId = idGenerator.nextId()
            refreshLayout.isRefreshing = false
            bottomProgress.hide()
        }

        private fun getPageStart(page: Int): Int = if (startPage == page) {
            0
        } else {
            pageDivider[page - startPage - 1]
        }

        private fun getPageForPosition(position: Int): Int {
            if (position < 0) {
                return -1
            }
            val pageDivider = pageDivider
            var i = 0
            val n = pageDivider.size
            while (i < n) {
                if (position < pageDivider[i]) {
                    return i + startPage
                }
                i++
            }
            return -1
        }

        val pageForTop: Int
            get() = getPageForPosition(LayoutManagerUtils.getFirstVisibleItemPosition(layoutManager))
        val pageForBottom: Int
            get() = getPageForPosition(LayoutManagerUtils.getLastVisibleItemPosition(layoutManager))

        fun canGoTo(): Boolean = isContentShowing

        /**
         * Check range first!
         *
         * @param page the target page
         * @throws IndexOutOfBoundsException
         */
        @Throws(IndexOutOfBoundsException::class)
        fun goTo(page: Int) {
            if (page < 0 || (page >= pages && pages != 0)) {
                throw IndexOutOfBoundsException("Page count is $pages, page is $page")
            } else if (page in startPage until endPage) {
                cancelCurrentTask()
                val position = getPageStart(page)
                recyclerView.stopScroll()
                LayoutManagerUtils.scrollToPositionWithOffset(
                    layoutManager,
                    position,
                    0,
                )
                onScrollToPosition(position)
            } else if (page == startPage - 1) {
                refreshLayout.isRefreshing = true
                bottomProgress.hide()
                currentTaskId = idGenerator.nextId()
                currentTaskType = TYPE_PRE_PAGE
                currentTaskPage = page
                getPageData(currentTaskId, currentTaskType, currentTaskPage, null, true)
            } else if (page == endPage) {
                refreshLayout.isRefreshing = false
                bottomProgress.show()
                currentTaskId = idGenerator.nextId()
                currentTaskType = TYPE_NEXT_PAGE
                currentTaskPage = page
                getPageData(currentTaskId, currentTaskType, currentTaskPage, null, true)
            } else {
                refreshLayout.isRefreshing = true
                bottomProgress.hide()
                currentTaskId = idGenerator.nextId()
                currentTaskType = TYPE_SOMEWHERE
                currentTaskPage = page
                getPageData(currentTaskId, currentTaskType, currentTaskPage, null, true)
            }
        }

        fun goTo(index: String?, isNext: Boolean) {
            refreshLayout.isRefreshing = true
            bottomProgress.hide()
            currentTaskId = idGenerator.nextId()
            currentTaskType = TYPE_SOMEWHERE
            currentTaskPage = 0
            getPageData(currentTaskId, currentTaskType, currentTaskPage, index, isNext)
        }

        fun scrollTo(position: Int) {
            cancelCurrentTask()
            recyclerView.stopScroll()
            LayoutManagerUtils.scrollToPositionWithOffset(layoutManager, position, 0)
            onScrollToPosition(position)
        }

        open fun saveInstanceState(superState: Parcelable?): Parcelable {
            if (items.isNotEmpty()) cancelCurrentTask()
            val bundle = Bundle()
            bundle.putParcelable(KEY_SUPER, superState)
            val shownView = viewTransition.shownViewIndex
            bundle.putInt(KEY_SHOWN_VIEW, shownView)
            bundle.putString(KEY_TIP, tipView.text.toString())

            // TODO It's a bad design
            val app = context.applicationContext as EhApplication
            if (savedDataId != IntIdGenerator.INVALID_ID) {
                app.removeGlobalStuff(savedDataId)
                savedDataId = IntIdGenerator.INVALID_ID
            }
            savedDataId = app.putGlobalStuff(items)
            bundle.putInt(KEY_DATA, savedDataId)
            bundle.putInt(KEY_NEXT_ID, idGenerator.nextId())
            bundle.putParcelable(KEY_PAGE_DIVIDER, pageDivider)
            bundle.putInt(KEY_START_PAGE, startPage)
            bundle.putInt(KEY_END_PAGE, endPage)
            bundle.putInt(KEY_PAGES, pages)
            bundle.putString(KEY_PREV, prev)
            bundle.putString(KEY_NEXT, next)
            return bundle
        }

        @Suppress("UNCHECKED_CAST")
        open fun restoreInstanceState(state: Parcelable): Parcelable? = if (state is Bundle) {
            viewTransition.showView(state.getInt(KEY_SHOWN_VIEW), false)
            tipView.text = state.getString(KEY_TIP)
            savedDataId = state.getInt(KEY_DATA)
            var newData: ArrayList<E>? = null
            val app = context.applicationContext as EhApplication
            if (savedDataId != IntIdGenerator.INVALID_ID) {
                newData = app.removeGlobalStuff(savedDataId) as ArrayList<E>?
                savedDataId = IntIdGenerator.INVALID_ID
                if (newData != null) {
                    items = newData
                }
            }
            idGenerator.resetTo(state.getInt(KEY_NEXT_ID))
            pageDivider = state.getParcelableCompat(KEY_PAGE_DIVIDER) ?: IntList()
            startPage = state.getInt(KEY_START_PAGE)
            endPage = state.getInt(KEY_END_PAGE)
            pages = state.getInt(KEY_PAGES)
            prev = state.getString(KEY_PREV)
            next = state.getString(KEY_NEXT)
            notifyDataSetChanged()
            if (newData == null) {
                pageDivider.clear()
                startPage = 0
                endPage = 0
                pages = 0
                prev = null
                next = null
                firstRefresh()
            }
            state.getParcelableCompat(KEY_SUPER)
        } else {
            state
        }

        companion object {
            const val TYPE_REFRESH = 0
            const val TYPE_PRE_PAGE = 1
            const val TYPE_PRE_PAGE_KEEP_POS = 2
            const val TYPE_NEXT_PAGE = 3
            const val TYPE_NEXT_PAGE_KEEP_POS = 4
            const val TYPE_SOMEWHERE = 5
            const val TYPE_REFRESH_PAGE = 6
            private val TAG = ContentHelper::class.java.simpleName
            private const val CHECK_DUPLICATE_RANGE = 50
            private const val KEY_SUPER = "super"
            private const val KEY_SHOWN_VIEW = "shown_view"
            private const val KEY_TIP = "tip"
            private const val KEY_DATA = "data"
            private const val KEY_NEXT_ID = "next_id"
            private const val KEY_PAGE_DIVIDER = "page_divider"
            private const val KEY_START_PAGE = "start_page"
            private const val KEY_END_PAGE = "end_page"
            private const val KEY_PAGES = "pages"
            private const val KEY_PREV = "prev"
            private const val KEY_NEXT = "next"
        }
    }
}
