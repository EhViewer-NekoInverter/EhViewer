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
import android.os.Bundle
import android.os.Parcelable
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import com.hippo.ehviewer.R
import com.hippo.util.getParcelableCompat
import com.hippo.yorozuya.NumberUtils

class AdvanceSearchTable(
    context: Context,
    attrs: AttributeSet? = null,
) : LinearLayout(context, attrs) {
    private var sh: CheckBox
    private var sto: CheckBox
    private var sr: CheckBox
    private var minRatingSpinner: Spinner
    private var sp: CheckBox
    private var spf: EditText
    private var spt: EditText
    private var sfl: CheckBox
    private var sfu: CheckBox
    private var sft: CheckBox

    init {
        orientation = VERTICAL
        val inflater = LayoutInflater.from(context)
        inflater.inflate(R.layout.widget_advance_search_table, this)
        val row0 = getChildAt(0) as ViewGroup
        sh = row0.getChildAt(0) as CheckBox
        sto = row0.getChildAt(1) as CheckBox
        val row1 = getChildAt(1) as ViewGroup
        sr = row1.getChildAt(0) as CheckBox
        minRatingSpinner = row1.getChildAt(1) as Spinner
        val row2 = getChildAt(2) as ViewGroup
        sp = row2.getChildAt(0) as CheckBox
        spf = row2.getChildAt(1) as EditText
        spt = row2.getChildAt(3) as EditText
        val row4 = getChildAt(4) as ViewGroup
        sfl = row4.getChildAt(0) as CheckBox
        sfu = row4.getChildAt(1) as CheckBox
        sft = row4.getChildAt(2) as CheckBox
        spt.setOnEditorActionListener { v: TextView, _: Int, _: KeyEvent? ->
            val nextView = v.focusSearch(FOCUS_DOWN)
            nextView?.requestFocus(FOCUS_DOWN)
            true
        }
    }

    var advanceSearch: Int
        get() {
            var advanceSearch = 0
            if (sh.isChecked) advanceSearch = advanceSearch or SH
            if (sto.isChecked) advanceSearch = advanceSearch or STO
            if (sfl.isChecked) advanceSearch = advanceSearch or SFL
            if (sfu.isChecked) advanceSearch = advanceSearch or SFU
            if (sft.isChecked) advanceSearch = advanceSearch or SFT
            return advanceSearch
        }
        set(advanceSearch) {
            sh.isChecked = NumberUtils.isNonZero(advanceSearch and SH)
            sto.isChecked = NumberUtils.isNonZero(advanceSearch and STO)
            sfl.isChecked = NumberUtils.isNonZero(advanceSearch and SFL)
            sfu.isChecked = NumberUtils.isNonZero(advanceSearch and SFU)
            sft.isChecked = NumberUtils.isNonZero(advanceSearch and SFT)
        }

    var minRating: Int
        get() {
            val position = minRatingSpinner.selectedItemPosition
            return if (sr.isChecked && position >= 0) {
                position + 2
            } else {
                -1
            }
        }
        set(minRating) {
            if (minRating in 2..5) {
                sr.isChecked = true
                minRatingSpinner.setSelection(minRating - 2)
            } else {
                sr.isChecked = false
            }
        }

    var pageFrom: Int
        get() = if (sp.isChecked) {
            NumberUtils.parseIntOr(spf.text.toString(), -1)
        } else {
            -1
        }

        @SuppressLint("SetTextI18n")
        set(pageFrom) {
            if (pageFrom > 0) {
                spf.setText(pageFrom.toString())
                sp.isChecked = true
            } else {
                sp.isChecked = false
                spf.text = null
            }
        }

    var pageTo: Int
        get() = if (sp.isChecked) {
            NumberUtils.parseIntOr(spt.text.toString(), -1)
        } else {
            -1
        }

        @SuppressLint("SetTextI18n")
        set(pageTo) {
            if (pageTo > 0) {
                spt.setText(pageTo.toString())
                sp.isChecked = true
            } else {
                sp.isChecked = false
            }
        }

    override fun onSaveInstanceState(): Parcelable {
        val state = Bundle()
        state.putParcelable(STATE_KEY_SUPER, super.onSaveInstanceState())
        state.putInt(STATE_KEY_ADVANCE_SEARCH, advanceSearch)
        state.putInt(STATE_KEY_MIN_RATING, minRating)
        state.putInt(STATE_KEY_PAGE_FROM, pageFrom)
        state.putInt(STATE_KEY_PAGE_TO, pageTo)
        return state
    }

    override fun onRestoreInstanceState(state: Parcelable) {
        if (state is Bundle) {
            super.onRestoreInstanceState(state.getParcelableCompat(STATE_KEY_SUPER))
            advanceSearch = state.getInt(STATE_KEY_ADVANCE_SEARCH)
            minRating = state.getInt(STATE_KEY_MIN_RATING)
            pageFrom = state.getInt(STATE_KEY_PAGE_FROM)
            pageTo = state.getInt(STATE_KEY_PAGE_TO)
        } else {
            super.onRestoreInstanceState(state)
        }
    }

    companion object {
        const val SH = 0x1
        const val STO = 0x2
        const val SFL = 0x100
        const val SFU = 0x200
        const val SFT = 0x400
        private const val STATE_KEY_SUPER = "super"
        private const val STATE_KEY_ADVANCE_SEARCH = "advance_search"
        private const val STATE_KEY_MIN_RATING = "min_rating"
        private const val STATE_KEY_PAGE_FROM = "page_from"
        private const val STATE_KEY_PAGE_TO = "page_to"
    }
}
