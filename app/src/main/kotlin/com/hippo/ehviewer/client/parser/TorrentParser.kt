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

import com.hippo.ehviewer.client.exception.ParseException
import org.jsoup.Jsoup

object TorrentParser {
    private val PATTERN_TORRENT =
        Regex(""">\s?([0-9-]+) [0-9:]+</[\s\S]+>\s?([0-9.]+ [KMGT]iB)</[\s\S]+>\s?([0-9]+)</[\s\S]+>\s?([0-9]+)</[\s\S]+>\s?([0-9]+)</[\s\S]+</[^>]+>\s?([^<]+)</[\s\S]+onclick="document.location='([^"]+)'[^<]+>([^<]+)</a>""")

    fun parse(body: String): List<Result> {
        val torrentList = ArrayList<Result>()
        val d = Jsoup.parse(body)
        val es = d.select("form>div>table")
        for (e in es) {
            val html = e.html()
            if (!html.contains("Expunged")) {
                val match = PATTERN_TORRENT.find(html)
                    ?: throw ParseException("Can't parse torrent list")
                val groups = match.groupValues
                torrentList.add(
                    Result(
                        groups[1],
                        groups[2],
                        groups[3].toInt(),
                        groups[4].toInt(),
                        groups[5].toInt(),
                        ParserUtils.trim(groups[7]),
                        ParserUtils.trim(groups[8]),
                    ),
                )
            }
        }
        return torrentList
    }

    class Result(
        private val posted: String,
        private val size: String,
        private val seeds: Int,
        private val peers: Int,
        private val downloads: Int,
        val url: String,
        val name: String,
    ) {
        fun format() = "[$posted] $name [$size] [↑$seeds ↓$peers ✓$downloads]"
    }
}
