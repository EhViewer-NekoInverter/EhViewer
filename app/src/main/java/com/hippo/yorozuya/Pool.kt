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

package com.hippo.yorozuya

open class Pool<T>(private val maxSize: Int) {
    private val items: ArrayList<T>

    init {
        check(maxSize > 0) { "Pool size must > 0, it is $maxSize" }
        items = ArrayList(maxSize)
    }

    open fun push(item: T?) {
        if (item != null && items.size < maxSize) items.add(item)
    }

    open fun pop(): T? = if (items.isEmpty()) null else items.removeAt(items.lastIndex)
}

open class ConcurrentPool<T>(size: Int) : Pool<T>(size) {
    @Synchronized
    override fun push(item: T?) {
        super.push(item)
    }

    @Synchronized
    override fun pop(): T? = super.pop()
}
