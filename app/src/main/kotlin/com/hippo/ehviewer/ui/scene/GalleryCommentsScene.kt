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
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Looper
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.CharacterStyle
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.URLSpan
import android.text.style.UnderlineSpan
import android.util.Log
import android.view.ActionMode
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewAnimationUtils
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.core.text.getSpans
import androidx.core.text.inSpans
import androidx.core.text.set
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsAnimationCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DefaultItemAnimator
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.hippo.app.EditTextDialogBuilder
import com.hippo.easyrecyclerview.EasyRecyclerView
import com.hippo.easyrecyclerview.LinearDividerItemDecoration
import com.hippo.ehviewer.R
import com.hippo.ehviewer.UrlOpener
import com.hippo.ehviewer.WindowInsetsAnimationHelper
import com.hippo.ehviewer.client.EhClient
import com.hippo.ehviewer.client.EhFilter
import com.hippo.ehviewer.client.EhRequest
import com.hippo.ehviewer.client.EhUrl
import com.hippo.ehviewer.client.data.GalleryComment
import com.hippo.ehviewer.client.data.GalleryCommentList
import com.hippo.ehviewer.client.data.GalleryDetail
import com.hippo.ehviewer.client.data.ListUrlBuilder
import com.hippo.ehviewer.client.parser.VoteCommentParser
import com.hippo.ehviewer.dao.Filter
import com.hippo.ehviewer.ui.MainActivity
import com.hippo.util.ExceptionUtils
import com.hippo.util.ReadableTime
import com.hippo.util.TextUrl
import com.hippo.util.addTextToClipboard
import com.hippo.util.getParcelableCompat
import com.hippo.util.loadHtml
import com.hippo.util.toBBCode
import com.hippo.view.ViewTransition
import com.hippo.widget.FabLayout
import com.hippo.widget.LinkifyTextView
import com.hippo.widget.ObservedTextView
import com.hippo.yorozuya.AnimationUtils
import com.hippo.yorozuya.LayoutUtils
import com.hippo.yorozuya.ResourcesUtils
import com.hippo.yorozuya.collect.IntList
import kotlin.math.hypot
import rikka.core.res.resolveColor

class GalleryCommentsScene : ToolbarScene() {
    private var galleryDetail: GalleryDetail? = null
    private var recyclerView: EasyRecyclerView? = null
    private var fabLayout: FabLayout? = null
    private var fab: FloatingActionButton? = null
    private var editPanel: View? = null
    private var sendImage: ImageView? = null
    private var editText: EditText? = null
    private var adapter: CommentAdapter? = null
    private var viewTransition: ViewTransition? = null
    private var refreshLayout: SwipeRefreshLayout? = null
    private var sendDrawable: Drawable? = null
    private var pencilDrawable: Drawable? = null
    private var commentId: Long = 0
    private var inAnimation = false
        set(value) {
            field = value
            updateBackHandling()
        }
    private var showAllComments = false
    private var refreshingComments = false

    private val commentList: Array<GalleryComment>?
        get() = galleryDetail?.comments?.comments

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            handleArgs(arguments)
        } else {
            onRestore(savedInstanceState)
        }
    }

    private fun handleArgs(args: Bundle?) {
        args ?: return
        galleryDetail = args.getParcelableCompat(KEY_GALLERY_DETAIL)
        showAllComments = galleryDetail?.comments?.hasMore == false
    }

    private fun onRestore(savedInstanceState: Bundle) {
        galleryDetail = savedInstanceState.getParcelableCompat(KEY_GALLERY_DETAIL)
        showAllComments = galleryDetail?.comments?.hasMore == false
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putParcelable(KEY_GALLERY_DETAIL, galleryDetail)
    }

    override fun onCreateViewWithToolbar(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val view = inflater.inflate(R.layout.scene_gallery_comments, container, false)
        val rv = view.findViewById<EasyRecyclerView>(R.id.recycler_view)
        val tip = view.findViewById<TextView>(R.id.tip)
        val panel = view.findViewById<View>(R.id.edit_panel)
        val send = panel.findViewById<ImageView>(R.id.send)
        val input = panel.findViewById<EditText>(R.id.edit_text)
        val fabContainer = view.findViewById<FabLayout>(R.id.fab_layout)
        val fabButton = view.findViewById<FloatingActionButton>(R.id.fab)
        val refresh = view.findViewById<SwipeRefreshLayout>(R.id.refresh_layout)

        recyclerView = rv
        editPanel = panel
        sendImage = send
        editText = input
        fabLayout = fabContainer
        fab = fabButton
        refreshLayout = refresh

        ViewCompat.setWindowInsetsAnimationCallback(
            view,
            WindowInsetsAnimationHelper(
                WindowInsetsAnimationCompat.Callback.DISPATCH_MODE_STOP,
                panel,
                fabContainer,
            ),
        )
        refresh.setColorSchemeResources(
            R.color.loading_indicator_red,
            R.color.loading_indicator_purple,
            R.color.loading_indicator_blue,
            R.color.loading_indicator_cyan,
            R.color.loading_indicator_green,
            R.color.loading_indicator_yellow,
        )
        refresh.setOnRefreshListener { onRefresh() }
        val context = requireContext()
        ContextCompat.getDrawable(context, R.drawable.big_sad_pandroid)?.let { drawable ->
            drawable.setBounds(0, 0, drawable.intrinsicWidth, drawable.intrinsicHeight)
            tip.setCompoundDrawables(null, drawable, null, null)
        }
        sendDrawable = ContextCompat.getDrawable(context, R.drawable.v_send_dark_x24)
        pencilDrawable = ContextCompat.getDrawable(context, R.drawable.v_pencil_dark_x24)
        val commentAdapter = CommentAdapter().also { adapter = it }
        rv.apply {
            adapter = commentAdapter
            layoutManager = LinearLayoutManager(context, RecyclerView.VERTICAL, false)
            addItemDecoration(
                LinearDividerItemDecoration(
                    LinearDividerItemDecoration.VERTICAL,
                    theme.resolveColor(R.attr.dividerColor),
                    LayoutUtils.dpToPx(context, 1.0f),
                ).apply { setShowLastDivider(true) },
            )
            setHasFixedSize(true)
            (itemAnimator as? DefaultItemAnimator)?.supportsChangeAnimations = false
        }
        send.setOnClickListener { onSendClick() }
        input.customSelectionActionModeCallback = object : ActionMode.Callback {
            override fun onCreateActionMode(mode: ActionMode?, menu: Menu?): Boolean {
                requireActivity().menuInflater.inflate(R.menu.context_comment, menu)
                return true
            }

            override fun onPrepareActionMode(mode: ActionMode?, menu: Menu?): Boolean = true

            override fun onActionItemClicked(mode: ActionMode?, item: MenuItem?): Boolean {
                item ?: return true
                val text = input.editableText
                val start = input.selectionStart
                val end = input.selectionEnd
                when (item.itemId) {
                    R.id.action_bold -> text[start, end] = StyleSpan(Typeface.BOLD)
                    R.id.action_italic -> text[start, end] = StyleSpan(Typeface.ITALIC)
                    R.id.action_underline -> text[start, end] = UnderlineSpan()
                    R.id.action_strikethrough -> text[start, end] = StrikethroughSpan()
                    R.id.action_url -> {
                        val oldUrl = text.getSpans<URLSpan>(start, end)
                            .lastOrNull { !it.url.isNullOrEmpty() }?.url ?: "https://"
                        val builder = EditTextDialogBuilder(
                            context,
                            oldUrl,
                            getString(R.string.format_url),
                        ).apply {
                            setTitle(getString(R.string.format_url))
                            setPositiveButton(android.R.string.ok, null)
                        }
                        val dialog = builder.show()
                        dialog.getButton(DialogInterface.BUTTON_POSITIVE)?.setOnClickListener {
                            val url = builder.text.trim()
                            if (url.isEmpty()) {
                                builder.setError(getString(R.string.text_is_empty))
                                return@setOnClickListener
                            }
                            builder.setError(null)
                            text.clearSpan(start, end, true)
                            text[start, end] = URLSpan(url)
                            dialog.dismiss()
                        }
                    }
                    R.id.action_clear -> text.clearSpan(start, end, false)
                    else -> return false
                }
                mode?.finish()
                return true
            }

            override fun onDestroyActionMode(mode: ActionMode?) {}
        }
        fabButton.setOnClickListener {
            if (!inAnimation) {
                prepareNewComment()
                showEditPanel()
            }
        }
        addAboveSnackView(panel)
        addAboveSnackView(fabContainer)
        viewTransition = ViewTransition(rv, tip)
        updateView(false)
        return view
    }

    fun Spannable.clearSpan(start: Int, end: Int, url: Boolean) {
        val spans = if (url) getSpans<URLSpan>(start, end) else getSpans<CharacterStyle>(start, end)
        spans.forEach {
            val spanStart = getSpanStart(it)
            val spanEnd = getSpanEnd(it)
            removeSpan(it)
            if (spanStart < start) this[spanStart, start] = it
            if (spanEnd > end) this[end, spanEnd] = it
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        recyclerView?.stopScroll()
        recyclerView = null
        editPanel?.let(::removeAboveSnackView)
        editPanel = null
        fabLayout?.let(::removeAboveSnackView)
        fabLayout = null
        fab = null
        sendImage = null
        editText = null
        adapter = null
        viewTransition = null
        refreshLayout = null
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setTitle(R.string.gallery_comments)
        setNavigationIcon(R.drawable.v_arrow_left_dark_x24)
    }

    override fun onNavigationClick() {
        navigateBack()
    }

    private fun showFilterCommenterDialog(commenter: String?, position: Int) {
        val context = context ?: return
        commenter ?: return
        AlertDialog.Builder(context)
            .setMessage(getString(R.string.filter_the_commenter, commenter))
            .setPositiveButton(android.R.string.ok) { _, _ ->
                EhFilter.addFilter(
                    Filter().apply {
                        mode = EhFilter.MODE_COMMENTER
                        text = commenter
                    },
                )
                hideComment(position)
                showTip(R.string.filter_added, LENGTH_SHORT)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun hideComment(position: Int) {
        val currentComments = galleryDetail?.comments ?: return
        val oldComments = currentComments.comments ?: return
        currentComments.comments = oldComments.filterIndexed { index, _ -> index != position }.toTypedArray()
        adapter?.notifyDataSetChanged()
        updateView(true)
    }

    private fun voteComment(id: Long, vote: Int) {
        val context = context ?: return
        mainActivity ?: return
        val detail = galleryDetail ?: return
        EhRequest().apply {
            setMethod(EhClient.METHOD_VOTE_COMMENT)
            setArgs(detail.apiUid, detail.apiKey, detail.gid, detail.token, id, vote)
            setCallback(VoteCommentListener(context))
        }.enqueue(this)
    }

    @SuppressLint("InflateParams")
    fun showVoteStatusDialog(context: Context?, voteStatus: String?) {
        context ?: return
        val temp = voteStatus?.split(',')?.filter(String::isNotEmpty) ?: return
        val entries = temp.map { raw ->
            val str = raw.trim()
            val index = str.lastIndexOf(' ')
            if (index < 0) {
                Log.d(TAG, "Something wrong happened about vote state")
                str to ""
            } else {
                str.substring(0, index).trim() to str.substring(index + 1).trim()
            }
        }
        val builder = AlertDialog.Builder(context)
        val dialogContext = builder.context
        val inflater = LayoutInflater.from(dialogContext)
        val rv = (inflater.inflate(R.layout.dialog_recycler_view, null) as EasyRecyclerView).apply {
            adapter = object : RecyclerView.Adapter<InfoHolder>() {
                override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): InfoHolder = InfoHolder(inflater.inflate(R.layout.item_drawer_favorites, parent, false))

                override fun onBindViewHolder(holder: InfoHolder, position: Int) {
                    val (user, vote) = entries[position]
                    holder.key.text = user
                    holder.value.text = vote
                }

                override fun getItemCount(): Int = entries.size
            }
            layoutManager = LinearLayoutManager(dialogContext)
            addItemDecoration(
                LinearDividerItemDecoration(
                    LinearDividerItemDecoration.VERTICAL,
                    theme.resolveColor(R.attr.dividerColor),
                    LayoutUtils.dpToPx(dialogContext, 1.0f),
                ).apply {
                    setPadding(ResourcesUtils.attrDimensionPixelOffset(dialogContext, androidx.appcompat.R.attr.dialogPreferredPadding))
                },
            )
            clipToPadding = false
        }
        builder.setView(rv).show()
    }

    private fun showCommentDialog(position: Int, text: CharSequence) {
        val context = context ?: return
        val comment = commentList?.getOrNull(position) ?: return
        val menu = mutableListOf<String>()
        val menuId = IntList()
        val resources = context.resources
        menu.add(resources.getString(R.string.copy_comment_text))
        menuId.add(R.id.copy)
        if (!comment.uploader && !comment.editable) {
            menu.add(resources.getString(R.string.block_commenter))
            menuId.add(R.id.block_commenter)
        }
        if (comment.editable) {
            menu.add(resources.getString(R.string.edit_comment))
            menuId.add(R.id.edit_comment)
        }
        if (comment.voteUpAble) {
            menu.add(resources.getString(if (comment.voteUpEd) R.string.cancel_vote_up else R.string.vote_up))
            menuId.add(R.id.vote_up)
        }
        if (comment.voteDownAble) {
            menu.add(resources.getString(if (comment.voteDownEd) R.string.cancel_vote_down else R.string.vote_down))
            menuId.add(R.id.vote_down)
        }
        if (!comment.voteState.isNullOrEmpty()) {
            menu.add(resources.getString(R.string.check_vote_status))
            menuId.add(R.id.check_vote_status)
        }
        AlertDialog.Builder(context)
            .setItems(menu.toTypedArray()) { _, which ->
                if (which !in menuId.indices) return@setItems
                when (menuId[which]) {
                    R.id.copy -> requireActivity().addTextToClipboard(text, false)
                    R.id.block_commenter -> showFilterCommenterDialog(comment.user, position)
                    R.id.vote_up -> voteComment(comment.id, 1)
                    R.id.vote_down -> voteComment(comment.id, -1)
                    R.id.check_vote_status -> showVoteStatusDialog(context, comment.voteState)
                    R.id.edit_comment -> {
                        prepareEditComment(comment.id, text)
                        if (!inAnimation && editPanel?.isVisible == false) {
                            showEditPanel()
                        }
                    }
                }
            }.show()
    }

    fun onItemClick(parent: EasyRecyclerView?, view2: View?, position: Int): Boolean {
        val activity = mainActivity ?: return false
        val rv = parent ?: return false
        val itemView = view2 ?: return false
        val holder = rv.getChildViewHolder(itemView)
        if (holder is ActualCommentHolder) {
            val span = holder.comment.currentClickableSpan
            holder.comment.clearCurrentSpan()
            if (span is URLSpan) {
                UrlOpener.openUrl(activity, span.url, true, galleryDetail)
            } else {
                showCommentDialog(position, holder.sp)
            }
        } else if (holder is MoreCommentHolder && !refreshingComments && adapter != null) {
            refreshingComments = true
            showAllComments = true
            adapter?.notifyItemChanged(position)
            galleryDetailUrl?.let { url ->
                EhRequest().apply {
                    setMethod(EhClient.METHOD_GET_GALLERY_DETAIL)
                    setArgs(url)
                    setCallback(RefreshCommentListener(activity))
                }.enqueue(this)
            }
        }
        return true
    }

    private fun updateView(animation: Boolean) {
        viewTransition?.showView(if (commentList.isNullOrEmpty()) 1 else 0, animation)
    }

    private fun prepareNewComment() {
        commentId = 0
        sendImage?.setImageDrawable(sendDrawable)
    }

    private fun prepareEditComment(commentId: Long, text: CharSequence) {
        this.commentId = commentId
        editText?.setText(text)
        sendImage?.setImageDrawable(pencilDrawable)
    }

    private fun showEditPanelWithAnimation() {
        val fabButton = fab ?: return
        val panel = editPanel ?: return
        inAnimation = true
        fabButton.apply {
            translationX = 0.0f
            translationY = 0.0f
            scaleX = 1.0f
            scaleY = 1.0f
        }
        val fabEndX = panel.left + panel.width / 2 - fabButton.width / 2
        val fabEndY = panel.top + panel.height / 2 - fabButton.height / 2
        fabButton.animate().x(fabEndX.toFloat()).y(fabEndY.toFloat()).scaleX(0.0f).scaleY(0.0f)
            .setInterpolator(AnimationUtils.slowFastSlowInterpolator)
            .setDuration(300L).setListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    val currentFab = fab ?: return
                    val currentPanel = editPanel ?: return
                    currentFab.visibility = View.INVISIBLE
                    currentPanel.isVisible = true
                    val halfW = currentPanel.width / 2
                    val halfH = currentPanel.height / 2
                    ViewAnimationUtils.createCircularReveal(
                        currentPanel,
                        halfW,
                        halfH,
                        0f,
                        hypot(halfW.toDouble(), halfH.toDouble()).toFloat(),
                    ).setDuration(300L).apply {
                        addListener(object : AnimatorListenerAdapter() {
                            override fun onAnimationEnd(animation: Animator) {
                                inAnimation = false
                            }
                        })
                        start()
                    }
                }
            }).start()
    }

    private fun showEditPanel() {
        showEditPanelWithAnimation()
    }

    private fun hideEditPanelWithAnimation() {
        val panel = editPanel ?: return
        if (fab == null) return
        inAnimation = true
        val halfW = panel.width / 2
        val halfH = panel.height / 2
        ViewAnimationUtils.createCircularReveal(
            panel,
            halfW,
            halfH,
            hypot(halfW.toDouble(), halfH.toDouble()).toFloat(),
            0.0f,
        ).setDuration(300L).apply {
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    val currentFab = fab ?: return
                    val currentPanel = editPanel ?: return
                    if (Looper.myLooper() != Looper.getMainLooper()) {
                        // Some devices may run this block in non-UI thread.
                        return
                    }
                    currentPanel.isVisible = false
                    currentFab.isVisible = true
                    val fabStartX = currentPanel.left + currentPanel.width / 2 - currentFab.width / 2
                    val fabStartY = currentPanel.top + currentPanel.height / 2 - currentFab.height / 2
                    currentFab.x = fabStartX.toFloat()
                    currentFab.y = fabStartY.toFloat()
                    currentFab.scaleX = 0.0f
                    currentFab.scaleY = 0.0f
                    currentFab.rotation = -45.0f
                    currentFab.animate().translationX(0.0f).translationY(0.0f).scaleX(1.0f).scaleY(1.0f)
                        .rotation(0.0f)
                        .setInterpolator(AnimationUtils.slowFastSlowInterpolator)
                        .setDuration(300L).setListener(object : AnimatorListenerAdapter() {
                            override fun onAnimationEnd(animation: Animator) {
                                inAnimation = false
                            }
                        }).start()
                }
            })
            start()
        }
    }

    private fun hideEditPanel() {
        hideSoftInput()
        hideEditPanelWithAnimation()
    }

    private val galleryDetailUrl: String?
        get() = galleryDetail?.takeIf { it.gid != -1L && it.token != null }?.let {
            EhUrl.getGalleryDetailUrl(it.gid, it.token, 0, showAllComments)
        }

    private fun onSendClick() {
        val context = context ?: return
        mainActivity ?: return
        val input = editText ?: return
        if (inAnimation) return
        val comment = input.text.toBBCode()
        if (comment.isEmpty()) return
        val url = galleryDetailUrl ?: return
        EhRequest().apply {
            setMethod(EhClient.METHOD_GET_COMMENT_GALLERY)
            setArgs(url, comment, if (commentId != 0L) commentId.toString() else null)
            setCallback(CommentGalleryListener(context, commentId))
        }.enqueue(this)
        hideSoftInput()
        hideEditPanel()
    }

    override fun localBackAction(): (() -> Unit)? = when {
        inAnimation -> ({})
        editPanel?.isVisible == true -> ::hideEditPanel
        else -> null
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun onRefreshGallerySuccess(result: GalleryCommentList?) {
        val detail = galleryDetail ?: return
        val currentAdapter = adapter ?: return
        refreshLayout?.isRefreshing = false
        refreshingComments = false
        detail.comments = result
        currentAdapter.notifyDataSetChanged()
        updateView(true)
        setResult(RESULT_OK, Bundle().apply { putParcelable(KEY_COMMENT_LIST, result) })
    }

    private fun onRefreshGalleryFailure() {
        val currentAdapter = adapter ?: return
        refreshLayout?.isRefreshing = false
        refreshingComments = false
        val position = currentAdapter.itemCount - 1
        if (position >= 0) {
            currentAdapter.notifyItemChanged(position)
        }
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun onCommentGallerySuccess(result: GalleryCommentList) {
        val detail = galleryDetail ?: return
        val currentAdapter = adapter ?: return
        detail.comments = result
        currentAdapter.notifyDataSetChanged()
        setResult(RESULT_OK, Bundle().apply { putParcelable(KEY_COMMENT_LIST, result) })
        editText?.setText("")
        updateView(true)
    }

    private fun onVoteCommentSuccess(result: VoteCommentParser.Result) {
        val currentAdapter = adapter ?: return
        val comments = commentList ?: return
        val position = comments.indexOfFirst { it.id == result.id }
        if (position == -1) {
            Log.d(TAG, "Can't find comment with id ${result.id}")
            return
        }
        val comment = comments[position]
        comment.score = result.score
        if (result.expectVote > 0) {
            comment.voteUpEd = result.vote != 0
            comment.voteDownEd = false
        } else {
            comment.voteDownEd = result.vote != 0
            comment.voteUpEd = false
        }
        currentAdapter.notifyItemChanged(position)
        setResult(RESULT_OK, Bundle().apply { putParcelable(KEY_COMMENT_LIST, galleryDetail?.comments) })
    }

    private fun onRefresh() {
        if (!refreshingComments && adapter != null) {
            val activity = requireActivity() as MainActivity
            refreshingComments = true
            galleryDetailUrl?.let { url ->
                EhRequest().apply {
                    setMethod(EhClient.METHOD_GET_GALLERY_DETAIL)
                    setArgs(url)
                    setCallback(RefreshCommentListener(activity))
                }.enqueue(this)
            }
        }
    }

    private inner class RefreshCommentListener(context: Context) : EhCallback<GalleryCommentsScene?, GalleryDetail>(context) {
        override fun onSuccess(result: GalleryDetail) {
            onRefreshGallerySuccess(result.comments)
        }

        override fun onFailure(e: Exception) {
            onRefreshGalleryFailure()
        }

        override fun onCancel() {}
    }

    private inner class CommentGalleryListener(context: Context, private val commentId: Long) : EhCallback<GalleryCommentsScene?, GalleryCommentList>(context) {
        override fun onSuccess(result: GalleryCommentList) {
            showTip(
                if (commentId != 0L) R.string.edit_comment_successfully else R.string.comment_successfully,
                LENGTH_SHORT,
            )
            onCommentGallerySuccess(result)
        }

        override fun onFailure(e: Exception) {
            showTip(
                """
                ${content.getString(if (commentId != 0L) R.string.edit_comment_failed else R.string.comment_failed)}
                ${ExceptionUtils.getReadableString(e)}
                """.trimIndent(),
                LENGTH_LONG,
            )
        }

        override fun onCancel() {}
    }

    private inner class VoteCommentListener(context: Context) : EhCallback<GalleryCommentsScene?, VoteCommentParser.Result>(context) {
        override fun onSuccess(result: VoteCommentParser.Result) {
            val tipRes = when {
                result.expectVote > 0 && result.vote != 0 -> R.string.vote_up_successfully
                result.expectVote > 0 -> R.string.cancel_vote_up_successfully
                result.vote != 0 -> R.string.vote_down_successfully
                else -> R.string.cancel_vote_down_successfully
            }
            showTip(tipRes, LENGTH_SHORT)
            onVoteCommentSuccess(result)
        }

        override fun onFailure(e: Exception) {
            showTip(R.string.vote_failed, LENGTH_LONG)
        }

        override fun onCancel() {}
    }

    private class InfoHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val key: TextView = itemView.findViewById(R.id.key)
        val value: TextView = itemView.findViewById(R.id.value)
    }

    private abstract class CommentHolder(inflater: LayoutInflater, resId: Int, parent: ViewGroup?) : RecyclerView.ViewHolder(inflater.inflate(resId, parent, false))

    private class MoreCommentHolder(inflater: LayoutInflater, parent: ViewGroup?) : CommentHolder(inflater, R.layout.item_gallery_comment_more, parent)

    private class ProgressCommentHolder(inflater: LayoutInflater, parent: ViewGroup?) : CommentHolder(inflater, R.layout.item_gallery_comment_progress, parent)

    private inner class ActualCommentHolder(inflater: LayoutInflater, parent: ViewGroup?) : CommentHolder(inflater, R.layout.item_gallery_comment, parent) {
        private val user: TextView = itemView.findViewById(R.id.user)
        private val time: TextView = itemView.findViewById(R.id.time)
        val comment: LinkifyTextView = itemView.findViewById(R.id.comment)
        lateinit var sp: CharSequence

        private fun generateComment(
            context: Context,
            textView: ObservedTextView,
            comment: GalleryComment,
        ): CharSequence {
            sp = loadHtml(comment.comment, textView)
            val ssb = SpannableStringBuilder(sp)
            if (comment.id != 0L && comment.score != 0) {
                val score = comment.score
                val scoreString = if (score > 0) "+$score" else score.toString()
                ssb.append("  ").inSpans(
                    RelativeSizeSpan(0.8f),
                    StyleSpan(Typeface.BOLD),
                    ForegroundColorSpan(theme.resolveColor(android.R.attr.textColorSecondary)),
                ) {
                    append(scoreString)
                }
            }
            if (comment.lastEdited != 0L) {
                val str = context.getString(R.string.last_edited, ReadableTime.getTimeAgo(comment.lastEdited))
                ssb.append("\n\n").inSpans(
                    RelativeSizeSpan(0.8f),
                    StyleSpan(Typeface.BOLD),
                    ForegroundColorSpan(theme.resolveColor(android.R.attr.textColorSecondary)),
                ) {
                    append(str)
                }
            }
            return TextUrl.handleTextUrl(ssb)
        }

        fun bind(value: GalleryComment) {
            user.text = if (value.uploader) getString(R.string.comment_user_uploader, value.user) else value.user
            user.setOnClickListener {
                if (value.user != "Anonymous") {
                    val lub = ListUrlBuilder().apply {
                        mode = ListUrlBuilder.MODE_UPLOADER
                        keyword = value.user
                    }
                    GalleryListScene.startScene(this@GalleryCommentsScene, lub)
                }
            }
            time.text = ReadableTime.getTimeAgo(value.time)
            comment.text = generateComment(comment.context, comment, value)
        }
    }

    private inner class CommentAdapter : RecyclerView.Adapter<CommentHolder>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CommentHolder = when (viewType) {
            TYPE_COMMENT -> ActualCommentHolder(layoutInflater, parent)
            TYPE_MORE -> MoreCommentHolder(layoutInflater, parent)
            TYPE_PROGRESS -> ProgressCommentHolder(layoutInflater, parent)
            else -> throw IllegalStateException("Invalid view type: $viewType")
        }

        override fun onBindViewHolder(holder: CommentHolder, position: Int) {
            context ?: return
            val comments = commentList ?: return
            holder.itemView.setOnClickListener {
                onItemClick(recyclerView, holder.itemView, position)
            }
            holder.itemView.isClickable = true
            holder.itemView.isFocusable = true
            if (holder is ActualCommentHolder) {
                comments.getOrNull(position)?.let(holder::bind)
            }
        }

        override fun getItemCount(): Int {
            val comments = commentList ?: return 0
            return if (galleryDetail?.comments?.hasMore == true) comments.size + 1 else comments.size
        }

        override fun getItemViewType(position: Int): Int {
            val size = commentList?.size ?: 0
            return if (position >= size) {
                if (refreshingComments) TYPE_PROGRESS else TYPE_MORE
            } else {
                TYPE_COMMENT
            }
        }
    }

    companion object {
        val TAG: String = GalleryCommentsScene::class.java.simpleName
        const val KEY_API_UID = "api_uid"
        const val KEY_API_KEY = "api_key"
        const val KEY_GID = "gid"
        const val KEY_TOKEN = "token"
        const val KEY_COMMENT_LIST = "comment_list"
        const val KEY_GALLERY_DETAIL = "gallery_detail"
        private const val TYPE_COMMENT = 0
        private const val TYPE_MORE = 1
        private const val TYPE_PROGRESS = 2
    }
}
