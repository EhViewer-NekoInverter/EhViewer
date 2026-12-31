/*
 * Copyright 2026 Moedog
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
package com.hippo.ehviewer.ui.dialog

import android.annotation.SuppressLint
import android.app.Activity
import android.content.DialogInterface
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.widget.BaseAdapter
import android.widget.ListView
import android.widget.PopupWindow
import android.widget.TextView
import androidx.appcompat.view.WindowCallbackWrapper
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsAnimationCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnLayout
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.google.android.material.card.MaterialCardView
import com.hippo.app.EditTextDialogBuilder
import com.hippo.ehviewer.R
import com.hippo.ehviewer.Settings
import com.hippo.ehviewer.client.EhTagDatabase
import com.hippo.ehviewer.client.EhTagDatabase.isTranslatable
import com.hippo.util.isAtLeastQ
import com.hippo.util.isAtLeastR
import com.hippo.yorozuya.LayoutUtils
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal fun showAddTagDialog(
    activity: Activity,
    lifecycleOwner: LifecycleOwner,
    draft: String,
    onMinimize: (String) -> Unit,
    onDiscard: () -> Unit,
    onSubmit: (String) -> Unit,
) {
    val builder = EditTextDialogBuilder(activity, draft, activity.getString(R.string.action_add_tag_tip)).apply {
        setTitle(R.string.action_add_tag)
        setPositiveButton(android.R.string.ok, null)
        setNegativeButton(android.R.string.cancel) { _, _ -> onDiscard() }
    }
    val input = builder.editText
    input.doOnLayout { view ->
        // Keep the initial, font-scaled height when fallback glyphs change the line metrics.
        view.updateLayoutParams { height = view.height }
    }
    val translate = Settings.showTagTranslations && isTranslatable(input.context)
    val inflater = LayoutInflater.from(input.context)
    val adapter = object : BaseAdapter() {
        var items = emptyList<EhTagDatabase.Suggestion>()

        override fun getCount() = items.size
        override fun getItem(position: Int) = items[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val row = convertView ?: inflater.inflate(R.layout.item_simple_list_2, parent, false)
            val suggestion = getItem(position)
            row.findViewById<TextView>(android.R.id.text1).text = suggestion.keyword
            row.findViewById<TextView>(android.R.id.text2).apply {
                text = suggestion.hint
                isVisible = suggestion.hint != null
            }
            return row
        }
    }

    @SuppressLint("InflateParams")
    val suggestionsCard = inflater.inflate(R.layout.dialog_popup_tag_suggestions, null) as MaterialCardView
    val suggestionsView = suggestionsCard.findViewById<ListView>(android.R.id.list)
    suggestionsView.adapter = adapter

    @Suppress("UsePropertyAccessSyntax")
    val popup = PopupWindow(suggestionsCard).apply {
        // The popup's outline draws the card shadow outside the list bounds.
        setBackgroundDrawable(
            GradientDrawable().apply {
                cornerRadius = suggestionsCard.radius
                color = suggestionsCard.cardBackgroundColor
            },
        )
        elevation = suggestionsCard.cardElevation
        suggestionsCard.cardElevation = 0f
        suggestionsCard.clipToOutline = true
        // Keep the dialog's editor as the IME target; the height is clipped to the keyboard top below.
        isFocusable = false
        inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
        windowLayoutType = WindowManager.LayoutParams.TYPE_APPLICATION_PANEL
        isOutsideTouchable = false
        if (isAtLeastQ) {
            isTouchModal = false
            setIsLaidOutInScreen(true)
        } else {
            // When the IME closes, legacy Android clips the panel to the dialog instead of the screen.
            isClippingEnabled = false
        }
    }
    val dialog = builder.create().apply {
        setCanceledOnTouchOutside(false)
        setOnCancelListener { onDiscard() }
        show()
    }
    val window = requireNotNull(dialog.window)
    @Suppress("DEPRECATION")
    window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    val visibleFrame = Rect()
    val activityFrame = Rect()
    val activityDecor = activity.window.decorView
    val activityLocation = IntArray(2)
    val inputLocation = IntArray(2)
    val legacyKeyboardThreshold = LayoutUtils.dpToPx(input.context, 48f)
    val maxHeight = LayoutUtils.dpToPx(input.context, 256f)
    val bottomGap = input.resources.getDimensionPixelSize(R.dimen.gallery_search_bar_margin_v)
    val imeType = WindowInsetsCompat.Type.ime()
    val navigationBarsType = WindowInsetsCompat.Type.navigationBars()
    val originalCallback = window.callback
    val touchSlop = ViewConfiguration.get(input.context).scaledWindowTouchSlop
    val outsideFrame = Rect()
    window.callback = object : WindowCallbackWrapper(originalCallback) {
        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            val decor = window.decorView
            val isOutsideTap = event.actionMasked == MotionEvent.ACTION_UP &&
                (event.x < -touchSlop || event.y < -touchSlop || event.x > decor.width + touchSlop || event.y > decor.height + touchSlop)
            if (isOutsideTap) {
                decor.getWindowVisibleDisplayFrame(visibleFrame)
                activityDecor.getWindowVisibleDisplayFrame(outsideFrame)
                // Do not minimize on an IME touch misrouted to the dialog.
                if (event.rawY < minOf(visibleFrame.bottom, outsideFrame.bottom)) {
                    val text = builder.text
                    if (text.isBlank()) onDiscard() else onMinimize(text)
                    dialog.dismiss()
                    return true
                }
            }
            return super.dispatchTouchEvent(event)
        }
    }
    var measuredWidth = -1
    var contentHeight = 0
    var wantsSuggestions = false
    var queryJob: Job? = null
    var completing = false

    fun hideSuggestions() {
        wantsSuggestions = false
        popup.dismiss()
    }

    fun positionSuggestions() {
        if (!wantsSuggestions || !input.isLaidOut) return
        if (!input.hasFocus()) {
            hideSuggestions()
            return
        }
        input.getWindowVisibleDisplayFrame(visibleFrame)
        input.getLocationOnScreen(inputLocation)
        val inputBottom = inputLocation[1] + input.height
        activityDecor.getWindowVisibleDisplayFrame(activityFrame)
        val activityInsets = ViewCompat.getRootWindowInsets(activityDecor)
        val dialogInsets = ViewCompat.getRootWindowInsets(input)
        val imeBottomInset = maxOf(activityInsets?.getInsets(imeType)?.bottom ?: 0, dialogInsets?.getInsets(imeType)?.bottom ?: 0)
        val windowBottom = if (isAtLeastR) {
            activity.windowManager.currentWindowMetrics.bounds.bottom
        } else {
            activityDecor.getLocationOnScreen(activityLocation)
            activityLocation[1] + activityDecor.height
        }
        val navBar = activityInsets?.getInsetsIgnoringVisibility(navigationBarsType)?.bottom ?: 0
        val availableBottom = minOf(visibleFrame.bottom, activityFrame.bottom)
        // A floating dialog may receive zero IME insets even when the keyboard is visible.
        val frameInset = windowBottom - availableBottom
        val keyboardInset = maxOf(imeBottomInset, frameInset.takeIf { it - navBar > legacyKeyboardThreshold } ?: 0)
        val popupBottom = minOf(availableBottom, windowBottom - maxOf(keyboardInset, navBar))
        val availableHeight = popupBottom - bottomGap - inputBottom
        if (availableHeight <= 0 || input.width == 0) {
            if (popup.isShowing && popup.height != 0) popup.update(0, 0)
            return
        }
        // Keep the list's intrinsic height independent of the animated IME bounds.
        if (measuredWidth != input.width) {
            suggestionsView.measure(
                View.MeasureSpec.makeMeasureSpec(input.width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(maxHeight, View.MeasureSpec.AT_MOST),
            )
            measuredWidth = input.width
            contentHeight = suggestionsView.measuredHeight
        }
        val keyboardLimit = (keyboardInset - navBar).takeIf { it > 0 } ?: maxHeight
        val height = minOf(contentHeight, keyboardLimit, availableHeight)
        // Before Android 10 the popup uses the dialog's window origin, not the visible display frame.
        if (!isAtLeastQ) input.getLocationInWindow(inputLocation)
        val x = inputLocation[0]
        val y = inputLocation[1] + input.height
        if (popup.isShowing) {
            popup.update(x, y, input.width, height)
        } else {
            popup.width = input.width
            popup.height = height
            popup.showAtLocation(input, Gravity.TOP or Gravity.START, x, y)
        }
    }

    val positionListener = ViewTreeObserver.OnPreDrawListener {
        positionSuggestions()
        true
    }
    input.viewTreeObserver.addOnPreDrawListener(positionListener)
    ViewCompat.setOnApplyWindowInsetsListener(input) { _, insets ->
        input.postInvalidateOnAnimation()
        insets
    }
    ViewCompat.setWindowInsetsAnimationCallback(
        input,
        object : WindowInsetsAnimationCompat.Callback(DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
            override fun onProgress(insets: WindowInsetsCompat, runningAnimations: List<WindowInsetsAnimationCompat>): WindowInsetsCompat {
                if (runningAnimations.any { it.typeMask and imeType != 0 }) input.postInvalidateOnAnimation()
                return insets
            }

            override fun onEnd(animation: WindowInsetsAnimationCompat) {
                if (animation.typeMask and imeType != 0) input.postInvalidateOnAnimation()
            }
        },
    )
    popup.setOnDismissListener {
        queryJob?.cancel()
        wantsSuggestions = false
    }
    val watcher = input.doAfterTextChanged { editable ->
        queryJob?.cancel()
        if (completing) return@doAfterTextChanged hideSuggestions()
        val value = editable.toString()
        val cursor = input.selectionEnd.coerceIn(0, value.length)
        val start = value.lastIndexOf(',', cursor - 1) + 1
        val end = value.indexOf(',', cursor).let { if (it == -1) value.length else it }
        val query = value.substring(start, end).trim()
        if (query.isEmpty()) return@doAfterTextChanged hideSuggestions()
        queryJob = lifecycleOwner.lifecycleScope.launch {
            val suggestions = EhTagDatabase.suggest(query, translate)
            if (!dialog.isShowing) return@launch
            if (!input.hasFocus() || input.selectionEnd != cursor || suggestions.isEmpty()) {
                hideSuggestions()
                return@launch
            }
            adapter.items = suggestions
            adapter.notifyDataSetChanged()
            measuredWidth = -1
            suggestionsView.setSelection(0)
            suggestionsView.setOnItemClickListener { _, _, position, _ ->
                val keyword = suggestions.getOrNull(position)?.keyword ?: return@setOnItemClickListener
                if (input.text.toString() != value) return@setOnItemClickListener
                if (input.selectionEnd !in start..end) {
                    hideSuggestions()
                    return@setOnItemClickListener
                }
                val prefix = EhTagDatabase.prefixToNamespace(keyword.substringBefore(':'))
                val tag = if (prefix == null || keyword.endsWith(':')) keyword else "$prefix:${keyword.substringAfter(':')}"
                val leadingSpace = if (start == 0) "" else " "
                val suffix = if (tag.endsWith(':') || end < value.length) "" else ", "
                val replacement = "$leadingSpace$tag$suffix"
                completing = true
                input.setText(value.replaceRange(start, end, replacement))
                input.setSelection(start + replacement.length)
                completing = false
            }
            wantsSuggestions = true
            positionSuggestions()
        }
    }
    val lifecycleObserver = object : DefaultLifecycleObserver {
        override fun onDestroy(owner: LifecycleOwner) = dialog.dismiss()
    }
    lifecycleOwner.lifecycle.addObserver(lifecycleObserver)
    dialog.setOnDismissListener {
        window.callback = originalCallback
        lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
        input.viewTreeObserver.removeOnPreDrawListener(positionListener)
        ViewCompat.setOnApplyWindowInsetsListener(input, null)
        ViewCompat.setWindowInsetsAnimationCallback(input, null)
        input.removeTextChangedListener(watcher)
        queryJob?.cancel()
        hideSuggestions()
    }
    dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
        onSubmit(builder.text.trim().removeSuffix(","))
        dialog.dismiss()
    }
}
