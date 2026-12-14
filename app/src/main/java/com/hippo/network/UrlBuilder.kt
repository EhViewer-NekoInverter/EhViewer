/*
 * Copyright (C) 2014-2015 Hippo Seven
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
package com.hippo.network

class UrlBuilder(private val rootUrl: String) {
    private val query = mutableMapOf<String, Any>()

    fun addQuery(key: String, value: Any) {
        query[key] = value
    }

    fun build(): String = buildString {
        append(rootUrl)
        if (query.isNotEmpty()) {
            append('?')
            query.entries.joinTo(this, separator = "&") { (key, value) -> "$key=$value" }
        }
    }
}
