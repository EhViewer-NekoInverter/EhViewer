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
package com.hippo.ehviewer.client.parser

import android.util.Log
import com.hippo.ehviewer.EhDB
import com.hippo.ehviewer.client.EhUtils
import com.hippo.ehviewer.client.data.BaseGalleryInfo
import com.hippo.ehviewer.client.data.GalleryInfo
import com.hippo.ehviewer.client.exception.EhException
import com.hippo.ehviewer.client.exception.ParseException
import com.hippo.util.ExceptionUtils
import com.hippo.util.JsoupUtils
import com.hippo.yorozuya.NumberUtils
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

object GalleryListParser {
    private val TAG = GalleryListParser::class.java.simpleName
    private const val NO_UNFILTERED_TEXT =
        "No unfiltered results in this page range. You either requested an invalid page or used too aggressive filters."
    private val PATTERN_RATING = Regex("""\d+px""")
    private val PATTERN_THUMB_SIZE = Regex("""height:(\d+)px;width:(\d+)px""")
    private val PATTERN_FAVORITE_SLOT =
        Regex("""background-color:rgba\((\d+),(\d+),(\d+),""")
    private val PATTERN_PAGES = Regex("""(\d+) page""")
    private val PATTERN_NEXT_PAGE = Regex("""p=(\d+)""")
    private val PATTERN_PREV = Regex("""prev=(\d+(-\d+)?)""")
    private val PATTERN_NEXT = Regex("""next=(\d+(-\d+)?)""")
    private val FAVORITE_SLOT_RGB = arrayOf(
        Triple("0", "0", "0"),
        Triple("240", "0", "0"),
        Triple("240", "160", "0"),
        Triple("208", "208", "0"),
        Triple("0", "128", "0"),
        Triple("144", "240", "64"),
        Triple("64", "176", "240"),
        Triple("0", "0", "240"),
        Triple("80", "0", "128"),
        Triple("224", "128", "224"),
    )

    private fun parseRating(ratingStyle: String): String? {
        val matches = PATTERN_RATING.findAll(ratingStyle).take(2).toList()
        if (matches.size < 2) {
            return null
        }
        val num1 = ParserUtils.parseInt(matches[0].value.removeSuffix("px"), Int.MIN_VALUE)
        val num2 = ParserUtils.parseInt(matches[1].value.removeSuffix("px"), Int.MIN_VALUE)
        var rate = 5
        if (num1 == Int.MIN_VALUE || num2 == Int.MIN_VALUE) {
            return null
        }
        rate -= num1 / 16
        return if (num2 == 21) {
            "${rate - 1}.5"
        } else {
            rate.toString()
        }
    }

    private fun parseFavoriteSlot(style: String): Int {
        val match = PATTERN_FAVORITE_SLOT.find(style)
        return if (match != null) {
            FAVORITE_SLOT_RGB.indexOf(
                Triple(
                    match.groupValues[1],
                    match.groupValues[2],
                    match.groupValues[3],
                ),
            )
        } else {
            -2
        }
    }

    private fun parseGalleryInfo(e: Element): GalleryInfo? {
        val gi: GalleryInfo = BaseGalleryInfo()

        // Title, gid, token (required)
        val glname = JsoupUtils.getElementByClass(e, "glname")
        if (glname != null) {
            var a = JsoupUtils.getElementByTag(glname, "a")
            if (a == null) {
                val parent = glname.parent()
                if (parent != null && "a" == parent.tagName()) {
                    a = parent
                }
            }
            if (a != null) {
                val result = GalleryDetailUrlParser.parse(a.attr("href"))
                if (result != null) {
                    gi.gid = result.gid
                    gi.token = result.token
                }
            }
            var child: Element = glname
            var children = glname.children()
            while (children.isNotEmpty()) {
                child = children[0]
                children = child.children()
            }
            gi.title = child.text().trim { it <= ' ' }
        }
        if (gi.title == null) {
            return null
        }

        // Tags
        val gts = e.select(".gt, .gtl")
        if (gts.isNotEmpty()) {
            gi.simpleTags = gts.map { it.attr("title") }.toTypedArray()
        }

        // Category
        gi.category = EhUtils.UNKNOWN
        var ce = JsoupUtils.getElementByClass(e, "cn")
        if (ce == null) {
            ce = JsoupUtils.getElementByClass(e, "cs")
        }
        if (ce != null) {
            gi.category = EhUtils.getCategory(ce.text())
        }

        // Thumb and pages
        val glthumb = JsoupUtils.getElementByClass(e, "glthumb")
        if (glthumb != null) {
            val img = glthumb.select("div:nth-child(1)>img").first()
            if (img != null) {
                // Thumb size
                val match = PATTERN_THUMB_SIZE.find(img.attr("style"))
                if (match != null) {
                    gi.thumbWidth = NumberUtils.parseIntOr(match.groupValues[2], 0)
                    gi.thumbHeight = NumberUtils.parseIntOr(match.groupValues[1], 0)
                } else {
                    Log.w(TAG, "Can't parse gallery info thumb size")
                    gi.thumbWidth = 0
                    gi.thumbHeight = 0
                }
                // Thumb url
                var url = img.attr("data-src")
                if (url.isEmpty()) {
                    url = img.attr("src")
                }
                if (url.isNotEmpty()) {
                    gi.thumb = url
                }
            }
            // Pages
            val div = glthumb.select("div:nth-child(2)>div:nth-child(2)>div:nth-child(2)").first()
            if (div != null) {
                val match = PATTERN_PAGES.find(div.text())
                if (match != null) {
                    gi.pages = NumberUtils.parseIntOr(match.groupValues[1], 0)
                }
            }
        }

        // Try extended and thumbnail version
        if (gi.thumb == null) {
            var gl = JsoupUtils.getElementByClass(e, "gl1e")
            if (gl == null) {
                gl = JsoupUtils.getElementByClass(e, "gl3t")
            }
            if (gl != null) {
                val img = JsoupUtils.getElementByTag(gl, "img")
                if (img != null) {
                    // Thumb size
                    val match = PATTERN_THUMB_SIZE.find(img.attr("style"))
                    if (match != null) {
                        gi.thumbWidth = NumberUtils.parseIntOr(match.groupValues[2], 0)
                        gi.thumbHeight = NumberUtils.parseIntOr(match.groupValues[1], 0)
                    } else {
                        Log.w(TAG, "Can't parse gallery info thumb size")
                        gi.thumbWidth = 0
                        gi.thumbHeight = 0
                    }
                    gi.thumb = img.attr("src")
                }
            }
        }

        // Posted
        val posted = e.getElementById("posted_" + gi.gid)
        if (posted != null) {
            gi.posted = posted.text().trim { it <= ' ' }
            gi.favoriteSlot = parseFavoriteSlot(posted.attr("style"))
        }
        if (gi.favoriteSlot < 0) {
            gi.favoriteSlot = if (EhDB.containLocalFavorites(gi.gid)) -1 else -2
        }

        // Rating
        val ir = JsoupUtils.getElementByClass(e, "ir")
        if (ir != null) {
            gi.rating = NumberUtils.parseFloatOr(parseRating(ir.attr("style")), -1.0f)
            // TODO The gallery may be rated even if it doesn't has one of these classes
            gi.rated = ir.hasClass("irr") || ir.hasClass("irg") || ir.hasClass("irb")
        }

        // Uploader and pages
        var gl = JsoupUtils.getElementByClass(e, "glhide")
        var uploaderIndex = 0
        var pagesIndex = 1
        if (gl == null) {
            // For extended
            gl = JsoupUtils.getElementByClass(e, "gl3e")
            uploaderIndex = 3
            pagesIndex = 4
        }
        if (gl != null) {
            val children = gl.children()
            if (children.size > uploaderIndex) {
                val div = children[uploaderIndex]
                gi.disowned = div.attr("style").contains("opacity:0.5")
                val a = div.children().first()
                gi.uploader = a?.text()?.trim { it <= ' ' } ?: div.text().trim { it <= ' ' }
            }
            if (children.size > pagesIndex) {
                val match = PATTERN_PAGES.find(children[pagesIndex].text())
                if (match != null) {
                    gi.pages = NumberUtils.parseIntOr(match.groupValues[1], 0)
                }
            }
        }
        // For thumbnail
        val gl5t = JsoupUtils.getElementByClass(e, "gl5t")
        if (gl5t != null) {
            val div = gl5t.select("div:nth-child(2)>div:nth-child(2)").first()
            if (div != null) {
                val match = PATTERN_PAGES.find(div.text())
                if (match != null) {
                    gi.pages = NumberUtils.parseIntOr(match.groupValues[1], 0)
                }
            }
        }

        // Favorite note
        val glfnote = JsoupUtils.getElementByClass(e, "glfnote")
        if (glfnote != null) {
            val favoriteNote = glfnote.text().trim { it <= ' ' }
            if (favoriteNote.isNotEmpty()) {
                gi.favoriteNote = favoriteNote
            }
        }
        gi.generateSLang()
        return gi
    }

    fun parse(body: String): Result {
        val d = Jsoup.parse(body)
        return parse(d, body)
    }

    fun parse(d: Document, body: String): Result {
        val result = Result()
        try {
            val prev = checkNotNull(d.getElementById("uprev"))
            val next = checkNotNull(d.getElementById("unext"))
            result.prev = PATTERN_PREV.find(prev.attr("href"))?.groupValues?.get(1)
            result.next = PATTERN_NEXT.find(next.attr("href"))?.groupValues?.get(1)
        } catch (e: Throwable) {
            ExceptionUtils.throwIfFatal(e)
            result.noWatchedTags = body.contains("<p>You do not have any watched tags")
            if (body.contains("No hits found</p>")) {
                val warn = d.getElementsByClass("searchwarn").text()
                if (warn.isEmpty()) {
                    return result
                } else {
                    throw EhException(warn)
                }
            }
        }
        try { // For toplists
            val ptt = d.getElementsByClass("ptt").first()
            if (ptt != null) {
                val es = ptt.child(0).child(0).children()
                result.pages = es[es.size - 2].text().trim { it <= ' ' }.toInt()
                val pageLink = checkNotNull(es[es.size - 1].children().first())
                val match = PATTERN_NEXT_PAGE.find(pageLink.attr("href"))
                if (match != null) {
                    result.nextPage = NumberUtils.parseIntOr(match.groupValues[1], 0)
                }
            }
        } catch (e: Throwable) {
            ExceptionUtils.throwIfFatal(e)
            Log.e(TAG, "Error", e)
        }
        try {
            val itg = checkNotNull(d.getElementsByClass("itg").first())
            val es = if (itg.tagName().equals("table", ignoreCase = true)) {
                itg.child(0).children()
            } else {
                itg.children()
            }
            val list = result.galleryInfoList
            // First one is table header, skip it
            for (i in es.indices) {
                val gi = parseGalleryInfo(es[i])
                if (gi != null) {
                    list.add(gi)
                }
            }
            if (list.isEmpty()) {
                if (es.size < 2 || NO_UNFILTERED_TEXT != es[1].text()) {
                    Log.d(TAG, "No gallery found")
                }
            }
        } catch (e: Throwable) {
            ExceptionUtils.throwIfFatal(e)
            Log.e(TAG, "Error", e)
            throw ParseException("Can't parse gallery list")
        }
        return result
    }

    class Result {
        var pages = 0
        var nextPage = 0
        var prev: String? = null
        var next: String? = null
        var noWatchedTags = false
        val galleryInfoList = mutableListOf<GalleryInfo>()
    }
}
