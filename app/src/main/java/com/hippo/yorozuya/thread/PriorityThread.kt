/*
 * Copyright 2015-2016 Hippo Seven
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

package com.hippo.yorozuya.thread

import android.os.Process
import java.util.concurrent.ThreadFactory
import java.util.concurrent.atomic.AtomicInteger

open class PriorityThread : Thread {
    private val priority: Int

    constructor(runnable: Runnable?, priority: Int) : super(runnable) {
        this.priority = priority
    }

    constructor(runnable: Runnable?, name: String?, priority: Int) : super(runnable, name) {
        this.priority = priority
    }

    override fun run() {
        Process.setThreadPriority(priority)
        super.run()
    }
}

open class PriorityThreadFactory(private val name: String?, private val priority: Int) : ThreadFactory {
    private val idGenerator = AtomicInteger()

    override fun newThread(r: Runnable): Thread = PriorityThread(r, "$name-${idGenerator.getAndIncrement()}", priority)
}
