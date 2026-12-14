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
package com.hippo.ehviewer.client.data

import android.os.Parcelable

interface GalleryInfo :
    AbstractGalleryInfo,
    Parcelable {
    fun generateSLang() {
        simpleLanguage = simpleTags?.let { generateSLangFromTags(it) }
            ?: title?.let { generateSLangFromTitle(it) }
    }

    private fun generateSLangFromTags(simpleTags: Array<String>): String? {
        for (tag in simpleTags) {
            val index = LANGUAGE_TAGS.indexOf(tag)
            if (index >= 0) {
                return S_LANGS[index]
            }
        }
        return null
    }

    private fun generateSLangFromTitle(title: String): String? {
        val index = LANGUAGE_PATTERNS.indexOfFirst { it.containsMatchIn(title) }
        return S_LANGS.getOrNull(index)
    }

    companion object {
        /**
         * ISO 639-1
         */
        private const val S_LANG_JA = "JA"
        private const val S_LANG_EN = "EN"
        private const val S_LANG_ZH = "ZH"
        private const val S_LANG_NL = "NL"
        private const val S_LANG_FR = "FR"
        private const val S_LANG_DE = "DE"
        private const val S_LANG_HU = "HU"
        private const val S_LANG_IT = "IT"
        private const val S_LANG_KO = "KO"
        private const val S_LANG_PL = "PL"
        private const val S_LANG_PT = "PT"
        private const val S_LANG_RU = "RU"
        private const val S_LANG_ES = "ES"
        private const val S_LANG_TH = "TH"
        private const val S_LANG_VI = "VI"
        val S_LANGS = arrayOf(
            S_LANG_EN,
            S_LANG_ZH,
            S_LANG_ES,
            S_LANG_KO,
            S_LANG_RU,
            S_LANG_FR,
            S_LANG_PT,
            S_LANG_TH,
            S_LANG_DE,
            S_LANG_IT,
            S_LANG_VI,
            S_LANG_PL,
            S_LANG_HU,
            S_LANG_NL,
        )
        private val LANGUAGE_PATTERNS = listOf(
            Regex(
                """[(\[]eng(?:lish)?[)\]]|英訳""",
                RegexOption.IGNORE_CASE,
            ),
            // [(（\[]ch(?:inese)?[)）\]]|[汉漢]化|中[国國][语語]|中文|中国翻訳
            Regex(
                """[(（\[]ch(?:inese)?[)）\]]|[汉漢]化|中[国國][语語]|中文|中国翻訳""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """[(\[]spanish[)\]]|[(\[]Español[)\]]|スペイン翻訳""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """[(\[]korean?[)\]]|韓国翻訳""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """[(\[]rus(?:sian)?[)\]]|ロシア翻訳""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """[(\[]fr(?:ench)?[)\]]|フランス翻訳""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """[(\[]portuguese|ポルトガル翻訳""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """[(\[]thai(?: ภาษาไทย)?[)\]]|แปลไทย|タイ翻訳""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """[(\[]german[)\]]|ドイツ翻訳""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """[(\[]italiano?[)\]]|イタリア翻訳""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """[(\[]vietnamese(?: Tiếng Việt)?[)\]]|ベトナム翻訳""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """[(\[]polish[)\]]|ポーランド翻訳""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """[(\[]hun(?:garian)?[)\]]|ハンガリー翻訳""",
                RegexOption.IGNORE_CASE,
            ),
            Regex(
                """[(\[]dutch[)\]]|オランダ翻訳""",
                RegexOption.IGNORE_CASE,
            ),
        )
        private val LANGUAGE_TAGS = listOf(
            "language:english",
            "language:chinese",
            "language:spanish",
            "language:korean",
            "language:russian",
            "language:french",
            "language:portuguese",
            "language:thai",
            "language:german",
            "language:italian",
            "language:vietnamese",
            "language:polish",
            "language:hungarian",
            "language:dutch",
        )
    }
}
