/*
 * Copyright 2026 Moedog
 *
 * This file is part of EhViewer
 *
 * EhViewer is free software: you can redistribute it and/or
 * modify it under the terms of the GNU General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * EhViewer is distributed in the hope that it will be useful, but
 * WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY
 * or FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with EhViewer.
 * If not, see <https://www.gnu.org/licenses/>.
 */
package com.hippo.ehviewer.spider

import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** @param speed the measured speed in KB/s */
class LowSpeedException(val minSpeed: Int, val speed: Int) : IOException("Download speed $speed KB/s stayed below $minSpeed KB/s")

// The seconds to wait for the first byte, which includes connecting and waiting for the response headers
private const val FIRST_BYTE_TIMEOUT = 10

// The seconds over which the speed is averaged
private const val SPEED_WINDOW = 2

/**
 * Runs [block], which has to report the number of bytes it receives through its parameter, and aborts it
 * with a [LowSpeedException] if the average speed over the last [SPEED_WINDOW] seconds drops below [minSpeed] KB/s.
 * Unlike a timeout, this doesn't limit how long a download may take as long as it keeps going fast enough.
 * A [minSpeed] of 0 disables the check.
 */
suspend fun <T> withMinSpeed(minSpeed: Int, block: suspend (onBytes: (Int) -> Unit) -> T): T {
    if (minSpeed <= 0) return block {}
    val received = AtomicLong()
    val tooSlow = AtomicBoolean()
    // Bytes per second at the moment the download was aborted
    val measuredSpeed = AtomicLong()
    return coroutineScope {
        val work = async { block { received.addAndGet(it.toLong()) } }
        val watchdog = launch {
            // Totals at the end of each of the last seconds, starting with the first byte
            val totals = ArrayDeque<Long>()
            var waited = 0
            while (true) {
                delay(1.seconds)
                val total = received.get()
                if (total == 0L && totals.isEmpty()) {
                    if (++waited >= FIRST_BYTE_TIMEOUT) {
                        tooSlow.set(true)
                        work.cancel()
                        return@launch
                    }
                    continue
                }
                totals.addLast(total)
                if (totals.size > SPEED_WINDOW + 1) totals.removeFirst()
                val speed = (totals.last() - totals.first()) / SPEED_WINDOW
                if (totals.size == SPEED_WINDOW + 1 && speed < minSpeed * 1024L) {
                    measuredSpeed.set(speed)
                    tooSlow.set(true)
                    work.cancel()
                    return@launch
                }
            }
        }
        try {
            work.await()
        } catch (e: CancellationException) {
            // Our own cancellation of the work is a failure of this download, not of the caller
            if (tooSlow.get()) throw LowSpeedException(minSpeed, (measuredSpeed.get() / 1024).toInt()) else throw e
        } finally {
            watchdog.cancel()
        }
    }
}
