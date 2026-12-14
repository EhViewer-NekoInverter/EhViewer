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

import android.util.Log
import java.util.Queue
import java.util.concurrent.Executor
import java.util.concurrent.ThreadFactory
import java.util.concurrent.atomic.AtomicInteger

open class InfiniteThreadExecutor(
    private val keepAliveMillis: Long,
    private val workQueue: Queue<Runnable>,
    private val threadFactory: ThreadFactory,
) : Executor {
    private val activeThreads = AtomicInteger()

    @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
    private val lock = java.lang.Object()
    private var emptyThreadCount = 0

    override fun execute(command: Runnable) {
        synchronized(lock) {
            workQueue.add(command)
            if (emptyThreadCount > 0) {
                --emptyThreadCount
                lock.notify()
                return
            }
        }
        threadFactory.newThread(Task()).start()
    }

    open val threadCount: Int
        get() = activeThreads.get()

    private inner class Task : Runnable {
        override fun run() {
            activeThreads.incrementAndGet()
            var hasWaited = false
            while (true) {
                val command = synchronized(lock) {
                    val next = workQueue.poll()
                    if (next == null && hasWaited) --emptyThreadCount
                    next
                } ?: break

                try {
                    command.run()
                } catch (e: Exception) {
                    Log.e(TAG, "Error running command", e)
                }

                synchronized(lock) {
                    ++emptyThreadCount
                    try {
                        lock.wait(keepAliveMillis)
                    } catch (e: InterruptedException) {
                        Log.w(TAG, "Worker interrupted while waiting", e)
                    }
                }
                hasWaited = true
            }
            activeThreads.decrementAndGet()
        }
    }

    companion object {
        private const val TAG = "InfiniteThreadExecutor"
    }
}
