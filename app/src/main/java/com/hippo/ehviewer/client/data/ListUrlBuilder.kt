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
package com.hippo.ehviewer.client.data

import android.os.Parcelable
import androidx.annotation.IntDef
import com.hippo.ehviewer.client.EhUrl
import com.hippo.ehviewer.client.EhUtils
import com.hippo.ehviewer.dao.QuickSearch
import com.hippo.ehviewer.widget.AdvanceSearchTable
import com.hippo.network.UrlBuilder
import com.hippo.util.encodeUTF8
import com.hippo.yorozuya.NumberUtils
import java.io.UnsupportedEncodingException
import java.net.URLDecoder
import kotlinx.parcelize.Parcelize

@Parcelize
data class ListUrlBuilder(
    @get:Mode @param:Mode
    var mode: Int = MODE_NORMAL,
    private var previousIndex: String? = null,
    private var nextIndex: String? = null,
    private var jumpToIndex: String? = null,
    var category: Int = EhUtils.NONE,
    private var searchKeyword: String? = null,
    var hash: String? = null,
    var advanceSearch: Int = -1,
    var minRating: Int = -1,
    var pageFrom: Int = -1,
    var pageTo: Int = -1,
    var isShowExpunged: Boolean = false,
) : Parcelable {
    fun reset() {
        mode = MODE_NORMAL
        previousIndex = null
        nextIndex = null
        jumpToIndex = null
        this.category = EhUtils.NONE
        searchKeyword = null
        advanceSearch = -1
        minRating = -1
        pageFrom = -1
        pageTo = -1
        isShowExpunged = false
        hash = null
    }

    fun setIndex(index: String?, isNext: Boolean = true) {
        nextIndex = index?.takeIf { isNext }
        previousIndex = index?.takeUnless { isNext }
    }

    fun setJumpTo(jumpTo: String?) {
        jumpToIndex = jumpTo
    }

    var keyword: String?
        get() = if (mode == MODE_UPLOADER) "uploader:$searchKeyword" else searchKeyword
        set(keyword) {
            searchKeyword = keyword
        }

    fun set(q: QuickSearch) {
        mode = q.mode
        this.category = q.category
        searchKeyword = q.keyword
        advanceSearch = q.advanceSearch
        minRating = q.minRating
        pageFrom = q.pageFrom
        pageTo = q.pageTo
        isShowExpunged = false
    }

    fun toQuickSearch(): QuickSearch {
        val q = QuickSearch()
        q.mode = mode
        q.category = this.category
        q.keyword = searchKeyword
        q.advanceSearch = advanceSearch
        q.minRating = minRating
        q.pageFrom = pageFrom
        q.pageTo = pageTo
        return q
    }

    fun equalsQuickSearch(q: QuickSearch?): Boolean = q != null &&
        q.mode == mode &&
        q.category == category &&
        q.keyword == searchKeyword &&
        q.advanceSearch == advanceSearch &&
        q.minRating == minRating &&
        q.pageFrom == pageFrom &&
        q.pageTo == pageTo

    /**
     * @param query xxx=yyy&mmm=nnn
     */
    // TODO page
    fun setQuery(query: String?) {
        reset()
        if (query.isNullOrEmpty()) {
            return
        }
        val queries = query.split('&')
        var category = 0
        var keyword: String? = null
        var enableAdvanceSearch = false
        var advanceSearch = 0
        var enableMinRating = false
        var minRating = -1
        var enablePage = false
        var pageFrom = -1
        var pageTo = -1
        for (str in queries) {
            val index = str.indexOf('=')
            if (index < 0) {
                continue
            }
            val key = str.substring(0, index)
            val value = str.substring(index + 1)
            when (key) {
                "f_cats" -> {
                    val cats = NumberUtils.parseIntOr(value, EhUtils.ALL_CATEGORY)
                    category = category or (cats.inv() and EhUtils.ALL_CATEGORY)
                }
                "f_doujinshi" -> if ("1" == value) {
                    category = category or EhUtils.DOUJINSHI
                }
                "f_manga" -> if ("1" == value) {
                    category = category or EhUtils.MANGA
                }
                "f_artistcg" -> if ("1" == value) {
                    category = category or EhUtils.ARTIST_CG
                }
                "f_gamecg" -> if ("1" == value) {
                    category = category or EhUtils.GAME_CG
                }
                "f_western" -> if ("1" == value) {
                    category = category or EhUtils.WESTERN
                }
                "f_non-h" -> if ("1" == value) {
                    category = category or EhUtils.NON_H
                }
                "f_imageset" -> if ("1" == value) {
                    category = category or EhUtils.IMAGE_SET
                }
                "f_cosplay" -> if ("1" == value) {
                    category = category or EhUtils.COSPLAY
                }
                "f_asianporn" -> if ("1" == value) {
                    category = category or EhUtils.ASIAN_PORN
                }
                "f_misc" -> if ("1" == value) {
                    category = category or EhUtils.MISC
                }
                "f_search" -> try {
                    keyword = URLDecoder.decode(value, "utf-8")
                } catch (_: UnsupportedEncodingException) {
                    // Ignore
                } catch (_: IllegalArgumentException) {
                }
                "advsearch" -> if ("1" == value) {
                    enableAdvanceSearch = true
                }
                "f_sh" -> if ("on" == value) {
                    advanceSearch = advanceSearch or AdvanceSearchTable.SH
                }
                "f_sto" -> if ("on" == value) {
                    advanceSearch = advanceSearch or AdvanceSearchTable.STO
                }
                "f_sfl" -> if ("on" == value) {
                    advanceSearch = advanceSearch or AdvanceSearchTable.SFL
                }
                "f_sfu" -> if ("on" == value) {
                    advanceSearch = advanceSearch or AdvanceSearchTable.SFU
                }
                "f_sft" -> if ("on" == value) {
                    advanceSearch = advanceSearch or AdvanceSearchTable.SFT
                }
                "f_sr" -> if ("on" == value) {
                    enableMinRating = true
                }
                "f_srdd" -> minRating = NumberUtils.parseIntOr(value, -1)
                "f_sp" -> if ("on" == value) {
                    enablePage = true
                }
                "f_spf" -> pageFrom = NumberUtils.parseIntOr(value, -1)
                "f_spt" -> pageTo = NumberUtils.parseIntOr(value, -1)
                "f_shash" -> hash = value
            }
        }
        this.category = category
        searchKeyword = keyword
        if (enableAdvanceSearch) {
            this.advanceSearch = advanceSearch
            if (enableMinRating) {
                this.minRating = minRating
            } else {
                this.minRating = -1
            }
            if (enablePage) {
                this.pageFrom = pageFrom
                this.pageTo = pageTo
            } else {
                this.pageFrom = -1
                this.pageTo = -1
            }
        } else {
            this.advanceSearch = -1
        }
    }

    fun build(): String = when (mode) {
        MODE_NORMAL, MODE_SUBSCRIPTION -> {
            val url: String = if (mode == MODE_NORMAL) {
                EhUrl.host
            } else {
                EhUrl.watchedUrl
            }
            val ub = UrlBuilder(url)
            if (this.category != EhUtils.NONE) {
                ub.addQuery("f_cats", category.inv() and EhUtils.ALL_CATEGORY)
            }
            // Search key
            searchKeyword?.run {
                val keyword = trim { it <= ' ' }
                if (keyword.isNotEmpty()) {
                    ub.addQuery("f_search", encodeUTF8(this))
                }
            }
            hash?.let {
                ub.addQuery("f_shash", it)
            }
            jumpToIndex?.let {
                ub.addQuery("seek", it)
            }
            previousIndex?.let {
                ub.addQuery("prev", it)
            }
            nextIndex?.let {
                ub.addQuery("next", it)
            }
            // Advance search
            if (advanceSearch != -1) {
                ub.addQuery("advsearch", "1")
                if (advanceSearch and AdvanceSearchTable.SH != 0) ub.addQuery("f_sh", "on")
                if (advanceSearch and AdvanceSearchTable.STO != 0) ub.addQuery("f_sto", "on")
                if (advanceSearch and AdvanceSearchTable.SFL != 0) ub.addQuery("f_sfl", "on")
                if (advanceSearch and AdvanceSearchTable.SFU != 0) ub.addQuery("f_sfu", "on")
                if (advanceSearch and AdvanceSearchTable.SFT != 0) ub.addQuery("f_sft", "on")
                // Set min star
                if (minRating != -1) {
                    ub.addQuery("f_sr", "on")
                    ub.addQuery("f_srdd", minRating)
                }
                // Pages
                if (pageFrom != -1 || pageTo != -1) {
                    ub.addQuery("f_sp", "on")
                    ub.addQuery("f_spf", if (pageFrom != -1) pageFrom.toString() else "")
                    ub.addQuery("f_spt", if (pageTo != -1) pageTo.toString() else "")
                }
            }
            ub.build()
        }
        MODE_UPLOADER -> {
            val builder = UrlBuilder(
                buildString {
                    append(EhUrl.host)
                    searchKeyword?.let {
                        append("uploader/")
                        append(encodeUTF8(it))
                    }
                },
            )
            previousIndex?.let { builder.addQuery("prev", it) }
            nextIndex?.let { builder.addQuery("next", it) }
            jumpToIndex?.let { builder.addQuery("seek", it) }
            builder.build()
        }
        MODE_TAG -> {
            val builder = UrlBuilder(
                buildString {
                    append(EhUrl.host)
                    searchKeyword?.let {
                        append("tag/")
                        append(encodeUTF8(it))
                    }
                },
            )
            previousIndex?.let { builder.addQuery("prev", it) }
            nextIndex?.let { builder.addQuery("next", it) }
            jumpToIndex?.let { builder.addQuery("seek", it) }
            builder.build()
        }
        MODE_WHATS_HOT -> EhUrl.popularUrl
        MODE_IMAGE_SEARCH -> {
            val ub = UrlBuilder(EhUrl.host)
            hash?.let {
                ub.addQuery("f_shash", it)
            }
            ub.build()
        }
        MODE_TOPLIST -> {
            val builder = UrlBuilder("${EhUrl.HOST_E}toplist.php")
            builder.addQuery("tl", encodeUTF8(searchKeyword.orEmpty()))
            jumpToIndex?.let { builder.addQuery("p", it) }
            builder.build()
        }
        else -> throw IllegalStateException("Unexpected value: $mode")
    }

    @IntDef(
        MODE_NORMAL,
        MODE_UPLOADER,
        MODE_TAG,
        MODE_WHATS_HOT,
        MODE_IMAGE_SEARCH,
        MODE_SUBSCRIPTION,
        MODE_TOPLIST,
    )
    @Retention(AnnotationRetention.SOURCE)
    private annotation class Mode
    companion object {
        const val MODE_NORMAL = 0x0
        const val MODE_UPLOADER = 0x1
        const val MODE_TAG = 0x2
        const val MODE_WHATS_HOT = 0x3
        const val MODE_IMAGE_SEARCH = 0x4
        const val MODE_SUBSCRIPTION = 0x5
        const val MODE_TOPLIST = 0x6
    }
}
