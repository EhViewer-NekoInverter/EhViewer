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
import com.hippo.ehviewer.client.exception.InsufficientFundsException
import com.hippo.ehviewer.client.exception.NoHAtHClientException
import com.hippo.ehviewer.client.exception.ParseException
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

object ArchiveParser {
    private const val CANCEL_LINK = "#db p a[onclick*=cancel_sessions]"
    private val UNLOCK_TIME = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2} [0-9]{2}:[0-9]{2}")
    private val PATTERN_CURRENT_FUNDS =
        Regex("<p>([\\d,]+) GP \\[[^]]*] &nbsp; ([\\d,]+) Credits \\[[^]]*]</p>")
    private val PATTERN_HATH_ARCHIVE =
        Regex("<p><a href=\"[^\"]*\" onclick=\"return do_hathdl\\('([0-9]+|org)'\\)\">([^<]+)</a></p>\\s*<p>([\\w. ]+)</p>\\s*<p>([\\w. ]+)</p>")
    private const val ERROR_NEED_HATH_CLIENT =
        "You must have a H@H client assigned to your account to use this feature."
    private const val ERROR_INSUFFICIENT_FUNDS =
        "You do not have enough funds to download this archive."

    fun parse(body: String): Result = parse(body, Jsoup.parse(body))

    fun parseCancellation(body: String): Result {
        val document = Jsoup.parse(body)
        if (document.getElementById("db") == null || document.selectFirst(CANCEL_LINK) != null) {
            throw ParseException("Could not verify archive cancellation")
        }
        return parse(body, document)
    }

    private fun parse(body: String, document: Document): Result {
        val archiveList = ArrayList<Archive>()
        document.select("#db>div>div").forEach { element ->
            if (element.childrenSize() > 0 && !element.attr("style").contains("color:#CCCCCC")) {
                runCatching {
                    val res = checkNotNull(element.selectFirst("form>input")).attr("value")
                    val name = checkNotNull(element.selectFirst("form>div>input")).attr("value")
                    val size = checkNotNull(element.selectFirst("p>strong")).text()
                    val cost = checkNotNull(element.selectFirst("div>strong")).text().replace(",", "")
                    Archive(res, name, size, cost, false)
                }.onSuccess {
                    archiveList.add(it)
                }.onFailure {
                    Log.e("ArchiveParser", "Error", it)
                }
            }
        }
        PATTERN_HATH_ARCHIVE.findAll(body).forEach { matchResult ->
            val (res, name, size, cost) = matchResult.groupValues.slice(1..4)
                .map { ParserUtils.trim(it) }
            val item = Archive(res, name, size, cost, true)
            archiveList.add(item)
        }
        val result = Result(archiveList, null, parseUnlockedArchive(document))
        PATTERN_CURRENT_FUNDS.find(body)?.groupValues?.run {
            val fundsGP = ParserUtils.parseInt(get(1), 0)
            val fundsC = ParserUtils.parseInt(get(2), 0)
            val funds = HomeParser.Funds(fundsGP, fundsC)
            result.funds = funds
        }
        return result
    }

    private fun parseUnlockedArchive(document: Document): UnlockedArchive? {
        val fields = document.selectFirst(CANCEL_LINK)?.closest("p")?.select("strong") ?: return null
        val type = when (fields.getOrNull(0)?.text()) {
            "original" -> ArchiveType.ORIGINAL
            "resample" -> ArchiveType.RESAMPLE
            else -> return null
        }
        val time = fields.getOrNull(1)?.text()?.takeIf(UNLOCK_TIME::matches) ?: return null
        return UnlockedArchive(type, time)
    }

    fun parseArchiveUrl(body: String): String? {
        if (body.contains(ERROR_NEED_HATH_CLIENT)) {
            throw NoHAtHClientException()
        } else if (body.contains(ERROR_INSUFFICIENT_FUNDS)) {
            throw InsufficientFundsException()
        }
        return Jsoup.parse(body).selectFirst("#continue>a[href]")
            ?.let { it.attr("href") + "?start=1" }
        // TODO: Check more errors
    }

    class Archive(
        val res: String,
        val name: String,
        val size: String,
        val cost: String,
        val isHAtH: Boolean,
    )

    enum class ArchiveType { ORIGINAL, RESAMPLE }

    data class UnlockedArchive(val type: ArchiveType, val unlockedAt: String)

    class Result(val archiveList: List<Archive>, var funds: HomeParser.Funds?, val unlockedArchive: UnlockedArchive?)
}
