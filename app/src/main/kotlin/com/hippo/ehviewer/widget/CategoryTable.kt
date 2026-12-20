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

import android.content.Context
import android.os.Bundle
import android.os.Parcelable
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TableLayout
import com.hippo.ehviewer.R
import com.hippo.ehviewer.client.EhUtils
import com.hippo.util.getParcelableCompat
import com.hippo.widget.CheckTextView

class CategoryTable(
    context: Context,
    attrs: AttributeSet? = null,
) : TableLayout(context, attrs) {
    private val doujinshi: CheckTextView
    private val manga: CheckTextView
    private val artistCG: CheckTextView
    private val gameCG: CheckTextView
    private val western: CheckTextView
    private val nonH: CheckTextView
    private val imageSets: CheckTextView
    private val cosplay: CheckTextView
    private val asianPorn: CheckTextView
    private val misc: CheckTextView
    private val entries: List<Pair<CheckTextView, Int>>

    init {
        LayoutInflater.from(context).inflate(R.layout.widget_category_table, this)
        val row0 = getChildAt(0) as ViewGroup
        doujinshi = row0.getChildAt(0) as CheckTextView
        manga = row0.getChildAt(1) as CheckTextView
        val row1 = getChildAt(1) as ViewGroup
        artistCG = row1.getChildAt(0) as CheckTextView
        gameCG = row1.getChildAt(1) as CheckTextView
        val row2 = getChildAt(2) as ViewGroup
        western = row2.getChildAt(0) as CheckTextView
        nonH = row2.getChildAt(1) as CheckTextView
        val row3 = getChildAt(3) as ViewGroup
        imageSets = row3.getChildAt(0) as CheckTextView
        cosplay = row3.getChildAt(1) as CheckTextView
        val row4 = getChildAt(4) as ViewGroup
        asianPorn = row4.getChildAt(0) as CheckTextView
        misc = row4.getChildAt(1) as CheckTextView
        entries = listOf(
            doujinshi to EhUtils.DOUJINSHI,
            manga to EhUtils.MANGA,
            artistCG to EhUtils.ARTIST_CG,
            gameCG to EhUtils.GAME_CG,
            western to EhUtils.WESTERN,
            nonH to EhUtils.NON_H,
            imageSets to EhUtils.IMAGE_SET,
            cosplay to EhUtils.COSPLAY,
            asianPorn to EhUtils.ASIAN_PORN,
            misc to EhUtils.MISC,
        )
        entries.forEach { (option, _) ->
            option.setOnLongClickListener { view ->
                val checked = option.isChecked
                entries.forEach { (other, _) ->
                    if (other !== view) other.isChecked = !checked
                }
                true
            }
        }
    }

    var category: Int
        get() = entries.fold(0) { acc, (box, flag) -> if (!box.isChecked) acc or flag else acc }
        set(value) {
            entries.forEach { (box, flag) -> box.isChecked = (value and flag) == 0 }
        }

    override fun onSaveInstanceState(): Parcelable = Bundle().apply {
        putParcelable(STATE_KEY_SUPER, super.onSaveInstanceState())
        putInt(STATE_KEY_CATEGORY, category)
    }

    override fun onRestoreInstanceState(state: Parcelable) {
        if (state is Bundle) {
            super.onRestoreInstanceState(state.getParcelableCompat(STATE_KEY_SUPER))
            category = state.getInt(STATE_KEY_CATEGORY)
        }
    }

    companion object {
        private const val STATE_KEY_SUPER = "super"
        private const val STATE_KEY_CATEGORY = "category"
    }
}
