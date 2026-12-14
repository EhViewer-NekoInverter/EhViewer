/*
 * Copyright 2015 Hippo Seven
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

import java.util.concurrent.atomic.AtomicInteger

class IntIdGenerator {
    private val id = AtomicInteger()

    constructor()

    constructor(init: Int) {
        setNextId(init)
    }

    fun nextId(): Int {
        var next: Int
        do {
            next = id.getAndIncrement()
        } while (next == INVALID_ID)
        return next
    }

    fun setNextId(id: Int) {
        check(id != INVALID_ID) { "Can't set INVALID_ID" }
        this.id.set(id)
    }

    companion object {
        const val INVALID_ID = -1
    }
}
