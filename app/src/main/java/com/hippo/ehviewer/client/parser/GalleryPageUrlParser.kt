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

import com.hippo.ehviewer.client.EhUrl
import com.hippo.yorozuya.NumberUtils

/**
 * Like http://exhentai.org/s/91ea4b6d89/901103-12
 */
object GalleryPageUrlParser {
    private val URL_STRICT_PATTERN = Regex(
        """https?://(?:${Regex.escape(EhUrl.DOMAIN_EX)}|${Regex.escape(EhUrl.DOMAIN_E)}|${Regex.escape(EhUrl.DOMAIN_LOFI)})/s/([0-9a-f]{10}|[0-9a-f]{40})/(\d+)-(\d+)""",
    )
    private val URL_PATTERN = Regex("""([0-9a-f]{10})/(\d+)-(\d+)""")

    fun parse(url: String?, strict: Boolean = true): Result? {
        url ?: return null
        val pattern = if (strict) URL_STRICT_PATTERN else URL_PATTERN
        val match = pattern.find(url) ?: return null
        val gid = NumberUtils.parseLongOr(match.groupValues[2], -1L)
        val page = NumberUtils.parseIntOr(match.groupValues[3], 0) - 1
        return if (gid < 0 || page < 0) {
            null
        } else {
            Result(gid, match.groupValues[1], page)
        }
    }

    class Result(val gid: Long, val pToken: String, val page: Int)
}
