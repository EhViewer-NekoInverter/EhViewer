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
import com.hippo.ehviewer.Settings
import com.hippo.ehviewer.client.EhFilter
import com.hippo.ehviewer.client.EhUtils
import com.hippo.ehviewer.client.EhUtils.getCategory
import com.hippo.ehviewer.client.data.BaseGalleryInfo
import com.hippo.ehviewer.client.data.GalleryComment
import com.hippo.ehviewer.client.data.GalleryCommentList
import com.hippo.ehviewer.client.data.GalleryDetail
import com.hippo.ehviewer.client.data.GalleryTagGroup
import com.hippo.ehviewer.client.data.LargePreviewSet
import com.hippo.ehviewer.client.data.NormalPreviewSet
import com.hippo.ehviewer.client.data.PreviewSet
import com.hippo.ehviewer.client.exception.EhException
import com.hippo.ehviewer.client.exception.OffensiveException
import com.hippo.ehviewer.client.exception.ParseException
import com.hippo.ehviewer.client.exception.PiningException
import com.hippo.util.ExceptionUtils
import com.hippo.util.JsoupUtils
import com.hippo.util.toEpochMillis
import com.hippo.yorozuya.NumberUtils
import com.hippo.yorozuya.trimAnd
import com.hippo.yorozuya.unescapeXml
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.format.MonthNames
import kotlinx.datetime.format.char
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.select.Elements
import org.jsoup.select.NodeTraversor
import org.jsoup.select.NodeVisitor

object GalleryDetailParser {
    private val TAG = GalleryDetailParser::class.java.simpleName
    private val PATTERN_ERROR = Regex("<div class=\"d\">\n<p>([^<]+)</p>")
    private val PATTERN_DETAIL = Regex(
        "var gid = (\\d+);.+?var token = \"([a-f0-9]+)\";.+?var apiuid = ([\\-\\d]+);.+?var apikey = \"([a-f0-9]+)\";",
        RegexOption.DOT_MATCHES_ALL,
    )
    private val PATTERN_TORRENT =
        Regex("<a[^<>]*onclick=\"return popUp\\('([^']+)'[^)]+\\)\">Torrent Download \\((\\d+)\\)</a>")
    private val PATTERN_ARCHIVE =
        Regex("<a[^<>]*onclick=\"return popUp\\('([^']+)'[^)]+\\)\">Archive Download</a>")
    private val PATTERN_COVER = Regex("width:(\\d+)px; height:(\\d+)px.+?url\\((.+?)\\)")
    private val PATTERN_PAGES =
        Regex("<tr><td[^<>]*>Length:</td><td[^<>]*>([\\d,]+) pages</td></tr>")
    private val PATTERN_PREVIEW_PAGES =
        Regex("<td[^>]+><a[^>]+>([\\d,]+)</a></td><td[^>]+>(?:<a[^>]+>)?&gt;(?:</a>)?</td>")
    private val PATTERN_PREVIEW =
        Regex("<a href=\"([^\"]+)\">(?:<div>)?<div title=\"Page (\\d+)(?:[^\"]+\"){2}\\D+(\\d+)\\D+(\\d+)[^(]+\\(([^)]+)\\)(?: -(\\d+))?(?:.*?data-orghash=\"([^\"]+)\")?")
    private val PATTERN_NEWER_DATE = Regex(", added (.+?)<br />")
    private val PATTERN_FAVORITE_SLOT =
        Regex("/fav.png\\); background-position:0px -(\\d+)px")
    private val EMPTY_GALLERY_TAG_GROUP_ARRAY = arrayOf<GalleryTagGroup>()
    private val EMPTY_GALLERY_COMMENT_ARRAY = GalleryCommentList(arrayOf(), false)

    // dd MMMM yyyy, HH:mm
    private val WEB_COMMENT_DATE_FORMAT = LocalDateTime.Format {
        day()
        char(' ')
        monthName(MonthNames.ENGLISH_FULL)
        char(' ')
        year()
        chars(", ")
        hour()
        char(':')
        minute()
    }
    private const val OFFENSIVE_STRING =
        "<p>(And if you choose to ignore this warning, you lose all rights to complain about it in the future.)</p>"
    private const val PINING_STRING = "<p>This gallery is pining for the fjords.</p>"

    @Throws(EhException::class)
    suspend fun parse(body: String): GalleryDetail {
        if (body.contains(OFFENSIVE_STRING)) {
            throw OffensiveException()
        }
        if (body.contains(PINING_STRING)) {
            throw PiningException()
        }

        // Error info
        PATTERN_ERROR.find(body)?.run { throw EhException(groupValues[1]) }
        val galleryDetail = GalleryDetail()
        val document = Jsoup.parse(body)
        parseDetail(galleryDetail, document, body)
        galleryDetail.tags = parseTagGroups(document)
        galleryDetail.comments = parseComments(document)
        galleryDetail.previewPages = parsePreviewPages(document)
        galleryDetail.previewSet = parsePreviewSet(body)

        // Generate simpleLanguage for local favorites
        galleryDetail.generateSLang()
        return galleryDetail
    }

    @Throws(ParseException::class)
    private suspend fun parseDetail(gd: GalleryDetail, d: Document, body: String) {
        PATTERN_DETAIL.find(body)?.apply {
            gd.gid = groupValues[1].toLongOrNull() ?: -1L
            gd.token = groupValues[2]
            gd.apiUid = groupValues[3].toLongOrNull() ?: -1L
            gd.apiKey = groupValues[4]
        } ?: throw ParseException("Can't parse gallery detail")
        if (gd.gid == -1L) {
            throw ParseException("Can't parse gallery detail")
        }
        PATTERN_TORRENT.find(body)?.run {
            gd.torrentUrl = groupValues[1].trim().unescapeXml()
            gd.torrentCount = groupValues[2].toIntOrNull() ?: 0
        }
        PATTERN_ARCHIVE.find(body)?.run {
            gd.archiveUrl = groupValues[1].trim().unescapeXml()
        }
        try {
            val gm = d.getElementsByClass("gm")[0]
            // Thumb url
            gm.getElementById("gd1")?.child(0)?.attr("style")?.trim()?.let {
                gd.thumb = PATTERN_COVER.find(it)?.run {
                    groupValues[3]
                }
            }

            // Title
            gd.title = gm.getElementById("gn")?.text()?.trim()

            // Jpn title
            gd.titleJpn = gm.getElementById("gj")?.text()?.trim()

            // Category
            val gdc = gm.getElementById("gdc")
            try {
                val categoryElement = checkNotNull(gdc).let {
                    JsoupUtils.getElementByClass(it, "cn")
                        ?: JsoupUtils.getElementByClass(it, "cs")
                }
                gd.category = getCategory(checkNotNull(categoryElement).text())
            } catch (e: Throwable) {
                ExceptionUtils.throwIfFatal(e)
                gd.category = EhUtils.UNKNOWN
            }

            // Uploader
            val gdn = gm.getElementById("gdn")
            if (gdn != null) {
                gd.disowned = gdn.attr("style").contains("opacity:0.5")
                gd.uploader = gdn.text().trim()
            } else {
                gd.uploader = ""
            }
            val gdd = gm.getElementById("gdd")
            gd.posted = ""
            gd.parent = ""
            gd.visible = ""
            gd.size = ""
            gd.pages = 0
            gd.favoriteCount = 0
            val es = checkNotNull(gdd).child(0).child(0).children()
            es.forEach {
                parseDetailInfo(gd, it)
            }

            // Rating count
            val ratingCount = gm.getElementById("rating_count")
            if (ratingCount != null) {
                gd.ratingCount = NumberUtils.parseIntOr(
                    ratingCount.text().trim(),
                    0,
                )
            } else {
                gd.ratingCount = 0
            }

            // Rating
            val ratingLabel = gm.getElementById("rating_label")
            if (ratingLabel != null) {
                val ratingStr = ratingLabel.text().trim()
                if ("Not Yet Rated" == ratingStr) {
                    gd.rating = -1.0f
                } else {
                    val index = ratingStr.indexOf(' ')
                    if (index == -1 || index >= ratingStr.length) {
                        gd.rating = 0f
                    } else {
                        gd.rating = NumberUtils.parseFloatOr(ratingStr.substring(index + 1), 0f)
                    }
                }
            } else {
                gd.rating = -1.0f
            }

            // Is favorited
            val gdf = gm.getElementById("gdf")
            gd.isFavorited = false
            if (gdf != null) {
                val favoriteName = gdf.text().trim()
                if (favoriteName == "Add to Favorites") {
                    gd.favoriteName = null
                } else {
                    gd.isFavorited = true
                    gd.favoriteName = gdf.text().trim()
                    PATTERN_FAVORITE_SLOT.find(body)?.run {
                        gd.favoriteSlot = ((groupValues[1].toIntOrNull() ?: 2) - 2) / 19
                    }
                }
            }
            if (gd.favoriteSlot == -2 && EhDB.containLocalFavorites(gd.gid)) {
                gd.favoriteSlot = -1
            }
        } catch (e: Throwable) {
            ExceptionUtils.throwIfFatal(e)
            throw ParseException("Can't parse gallery detail")
        }

        // Newer version
        d.getElementById("gnd")?.run {
            val dates = PATTERN_NEWER_DATE.findAll(body).map { it.groupValues[1] }.toList()
            select("a").forEachIndexed { index, element ->
                val gi = BaseGalleryInfo()
                val result = GalleryDetailUrlParser.parse(element.attr("href"))
                if (result != null) {
                    gi.gid = result.gid
                    gi.token = result.token
                    gi.title = element.text().trim()
                    gi.posted = dates[index]
                    gd.newerVersions.add(gi)
                }
            }
        }
    }

    private fun parseDetailInfo(gd: GalleryDetail, e: Element) {
        val es = e.children()
        if (es.size < 2) {
            return
        }
        val key = es[0].text().trim()
        val value = es[1].ownText().trim()
        if (key.startsWith("Posted")) {
            gd.posted = value
        } else if (key.startsWith("Parent")) {
            val a = es[1].children().first()
            if (a != null) {
                gd.parent = a.attr("href")
            }
        } else if (key.startsWith("Visible")) {
            gd.visible = value
        } else if (key.startsWith("Language")) {
            gd.language = value
        } else if (key.startsWith("File Size")) {
            gd.size = value
        } else if (key.startsWith("Length")) {
            val index = value.indexOf(' ')
            if (index >= 0) {
                gd.pages = NumberUtils.parseIntOr(value.substring(0, index), 1)
            } else {
                gd.pages = 1
            }
        } else if (key.startsWith("Favorited")) {
            when (value) {
                "Never" -> gd.favoriteCount = 0
                "Once" -> gd.favoriteCount = 1
                else -> {
                    val index = value.indexOf(' ')
                    if (index == -1) {
                        gd.favoriteCount = 0
                    } else {
                        gd.favoriteCount = NumberUtils.parseIntOr(value.substring(0, index), 0)
                    }
                }
            }
        }
    }

    private fun parseTagGroup(element: Element): GalleryTagGroup? = try {
        val group = GalleryTagGroup()
        var nameSpace = element.child(0).text()
        // Remove last ':'
        nameSpace = nameSpace.substring(0, nameSpace.length - 1)
        group.groupName = nameSpace
        val tags = element.child(1).children()
        tags.forEach {
            var tag = it.text()
            // Sometimes parody tag is followed with '|' and english translate, just remove them
            val index = tag.indexOf('|')
            if (index >= 0) {
                tag = tag.substring(0, index).trim()
            }
            // Vote status
            if (it.child(0).hasClass("tup")) {
                tag = "_U$tag"
            } else if (it.child(0).hasClass("tdn")) {
                tag = "_D$tag"
            }
            // Weak tag
            if (it.hasClass("gtw")) {
                tag = "_W$tag"
            }
            // Active tag
            if (it.hasClass("gtl")) {
                tag = "_L$tag"
            }
            group.add(tag)
        }
        group.ifEmpty { null }
    } catch (e: Throwable) {
        ExceptionUtils.throwIfFatal(e)
        Log.e(TAG, "Error", e)
        null
    }

    /**
     * Parse tag groups with HTML parser
     */
    fun parseTagGroups(document: Document): Array<GalleryTagGroup>? {
        return try {
            val taglist = checkNotNull(document.getElementById("taglist"))
            if (taglist.children().isEmpty()) return null
            val tagGroups = taglist.child(0).child(0).children()
            parseTagGroups(tagGroups)
        } catch (e: Throwable) {
            ExceptionUtils.throwIfFatal(e)
            Log.e(TAG, "Error", e)
            EMPTY_GALLERY_TAG_GROUP_ARRAY
        }
    }

    private fun parseTagGroups(trs: Elements): Array<GalleryTagGroup> = try {
        trs.mapNotNull { parseTagGroup(it) }.toTypedArray()
    } catch (e: Throwable) {
        ExceptionUtils.throwIfFatal(e)
        Log.e(TAG, "Error", e)
        EMPTY_GALLERY_TAG_GROUP_ARRAY
    }

    private fun parseComment(element: Element): GalleryComment? {
        return try {
            val comment = GalleryComment()
            // Id
            val name = checkNotNull(element.previousElementSibling()).attr("name")
            comment.id = name trimAnd { substring(1).toInt().toLong() }
            // Editable, vote up and vote down
            val c4 = JsoupUtils.getElementByClass(element, "c4")
            if (c4 != null) {
                if ("Uploader Comment" == c4.text()) {
                    comment.uploader = true
                }
                for (e in c4.children()) {
                    when (e.text()) {
                        "Vote+" -> {
                            comment.voteUpAble = true
                            comment.voteUpEd = e.attr("style").isNotBlank()
                        }
                        "Vote-" -> {
                            comment.voteDownAble = true
                            comment.voteDownEd = e.attr("style").isNotBlank()
                        }
                        "Edit" -> comment.editable = true
                    }
                }
            }
            // Vote state
            val c7 = JsoupUtils.getElementByClass(element, "c7")
            if (c7 != null) {
                comment.voteState = c7.text().trim()
            }
            // Score
            val c5 = JsoupUtils.getElementByClass(element, "c5")
            if (c5 != null) {
                val es = c5.children()
                if (es.isNotEmpty()) {
                    comment.score = NumberUtils.parseIntOr(
                        es[0].text().trim(),
                        0,
                    )
                }
            }
            // Time
            val c3 = checkNotNull(JsoupUtils.getElementByClass(element, "c3"))
            val temp = c3.ownText()
            val hasUserName = temp.endsWith(":")
            val time = if (hasUserName) temp.substring("Posted on ".length, temp.length - " by:".length) else temp.substring("Posted on ".length)
            comment.time = WEB_COMMENT_DATE_FORMAT.parse(time).toEpochMillis()
            // User
            comment.user = if (hasUserName) c3.child(0).text() else "Anonymous"
            // Comment
            val c6 = checkNotNull(JsoupUtils.getElementByClass(element, "c6"))
            for (e in c6.children()) {
                val tagName = e.tagName()
                // Fix underline support
                if ("span" == tagName && "text-decoration:underline;" == e.attr("style")) {
                    e.tagName("u")
                    // Temporary workaround, see https://github.com/jhy/jsoup/issues/1850
                } else if ("del" == tagName) {
                    e.tagName("s")
                }
            }
            comment.comment = c6.html()
            // Filter comment
            if (!comment.uploader) {
                val sEhFilter = EhFilter
                if (comment.score <= Settings.commentThreshold || !sEhFilter.filterCommenter(comment.user) || !sEhFilter.filterComment(comment.comment)) {
                    return null
                }
            }
            // Last edited
            val c8 = JsoupUtils.getElementByClass(element, "c8")
            if (c8 != null) {
                val e = c8.children().first()
                if (e != null) {
                    comment.lastEdited = WEB_COMMENT_DATE_FORMAT.parse(e.text()).toEpochMillis()
                }
            }
            comment
        } catch (e: Throwable) {
            ExceptionUtils.throwIfFatal(e)
            Log.e(TAG, "Error", e)
            null
        }
    }

    /**
     * Parse comments with HTML parser
     */
    fun parseComments(document: Document): GalleryCommentList = try {
        val cdiv = checkNotNull(document.getElementById("cdiv"))
        val c1s = cdiv.getElementsByClass("c1")
        val list = c1s.mapNotNull { parseComment(it) }
        val chd = cdiv.getElementById("chd")
        var hasMore = false
        checkNotNull(chd).let {
            NodeTraversor.traverse(
                object : NodeVisitor {
                    override fun head(node: Node, depth: Int) {
                        if (node is Element && node.text() == "click to show all") {
                            hasMore = true
                        }
                    }

                    override fun tail(node: Node, depth: Int) {}
                },
                it,
            )
        }
        GalleryCommentList(list.toTypedArray(), hasMore)
    } catch (e: Throwable) {
        ExceptionUtils.throwIfFatal(e)
        Log.e(TAG, "Error", e)
        EMPTY_GALLERY_COMMENT_ARRAY
    }

    /**
     * Parse preview pages with HTML parser
     */
    @Throws(ParseException::class)
    fun parsePreviewPages(document: Document): Int = try {
        val ptt = checkNotNull(document.getElementsByClass("ptt").first())
        val elements = ptt.child(0).child(0).children()
        elements[elements.size - 2].text().toInt()
    } catch (e: Throwable) {
        ExceptionUtils.throwIfFatal(e)
        Log.e(TAG, "Error", e)
        throw ParseException("Can't parse preview pages")
    }

    /**
     * Parse preview pages with regular expressions
     */
    @Throws(ParseException::class)
    fun parsePreviewPages(body: String): Int = PATTERN_PREVIEW_PAGES.find(body)?.groupValues?.get(1)?.toIntOrNull()
        ?: throw ParseException("Parse preview page count error")

    /**
     * Parse pages with regular expressions
     */
    @Throws(ParseException::class)
    fun parsePages(body: String): Int = PATTERN_PAGES.find(body)?.groupValues?.get(1)?.toIntOrNull()
        ?: throw ParseException("Parse pages error")

    /**
     * Parse previews with regular expressions
     */
    @Throws(ParseException::class)
    fun parsePreviewSet(body: String): PreviewSet {
        val largePreviewSet = LargePreviewSet()
        val normalPreviewSet = NormalPreviewSet()
        PATTERN_PREVIEW.findAll(body).forEach {
            val pageUrl = it.groupValues[1]
            val position = it.groupValues[2].toInt() - 1
            val url = it.groupValues[5]
            val offset = it.groupValues[6]
            val sha1 = it.groupValues[7]
            if (offset.isEmpty()) {
                largePreviewSet.addItem(position, url, pageUrl, sha1)
            } else {
                val width = it.groupValues[3].toInt()
                val height = it.groupValues[4].toInt()
                normalPreviewSet.addItem(position, url, offset.toInt(), 0, width, height, pageUrl, sha1)
            }
        }
        if (largePreviewSet.size > 0) return largePreviewSet
        if (normalPreviewSet.size > 0) return normalPreviewSet
        throw ParseException("Can't parse preview")
    }
}
