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
import com.hippo.yorozuya.NumberUtils

class CategoryTable(
    context: Context,
    attrs: AttributeSet? = null,
) : TableLayout(context, attrs),
    View.OnLongClickListener {
    private var doujinshi: CheckTextView
    private var manga: CheckTextView
    private var artistCG: CheckTextView
    private var gameCG: CheckTextView
    private var western: CheckTextView
    private var nonH: CheckTextView
    private var imageSets: CheckTextView
    private var cosplay: CheckTextView
    private var asianPorn: CheckTextView
    private var misc: CheckTextView
    private var options: Array<CheckTextView>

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
        options = arrayOf(
            doujinshi, manga, artistCG, gameCG, western, nonH, imageSets, cosplay, asianPorn, misc,
        )
        for (option in options) {
            option.setOnLongClickListener(this)
        }
    }

    override fun onLongClick(v: View): Boolean {
        if (v is CheckTextView) {
            val checked = v.isChecked
            for (option in options) {
                if (option !== v) {
                    option.isChecked = !checked
                }
            }
        }
        return true
    }

    var category: Int
        get() {
            var category = 0
            if (!doujinshi.isChecked) category = category or EhUtils.DOUJINSHI
            if (!manga.isChecked) category = category or EhUtils.MANGA
            if (!artistCG.isChecked) category = category or EhUtils.ARTIST_CG
            if (!gameCG.isChecked) category = category or EhUtils.GAME_CG
            if (!western.isChecked) category = category or EhUtils.WESTERN
            if (!nonH.isChecked) category = category or EhUtils.NON_H
            if (!imageSets.isChecked) category = category or EhUtils.IMAGE_SET
            if (!cosplay.isChecked) category = category or EhUtils.COSPLAY
            if (!asianPorn.isChecked) category = category or EhUtils.ASIAN_PORN
            if (!misc.isChecked) category = category or EhUtils.MISC
            return category
        }
        set(category) {
            doujinshi.isChecked = !NumberUtils.isNonZero(category and EhUtils.DOUJINSHI)
            manga.isChecked = !NumberUtils.isNonZero(category and EhUtils.MANGA)
            artistCG.isChecked = !NumberUtils.isNonZero(category and EhUtils.ARTIST_CG)
            gameCG.isChecked = !NumberUtils.isNonZero(category and EhUtils.GAME_CG)
            western.isChecked = !NumberUtils.isNonZero(category and EhUtils.WESTERN)
            nonH.isChecked = !NumberUtils.isNonZero(category and EhUtils.NON_H)
            imageSets.isChecked = !NumberUtils.isNonZero(category and EhUtils.IMAGE_SET)
            cosplay.isChecked = !NumberUtils.isNonZero(category and EhUtils.COSPLAY)
            asianPorn.isChecked = !NumberUtils.isNonZero(category and EhUtils.ASIAN_PORN)
            misc.isChecked = !NumberUtils.isNonZero(category and EhUtils.MISC)
        }

    override fun onSaveInstanceState(): Parcelable {
        val bundle = Bundle()
        bundle.putParcelable(STATE_KEY_SUPER, super.onSaveInstanceState())
        bundle.putInt(STATE_KEY_CATEGORY, category)
        return bundle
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
