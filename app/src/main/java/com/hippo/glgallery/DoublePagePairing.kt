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
package com.hippo.glgallery

import java.util.BitSet

internal object DoublePagePairing {
    @JvmStatic
    fun isSpread(detectedSpreads: BitSet, index: Int): Boolean = index >= 0 && detectedSpreads[index]

    @JvmStatic
    fun updateSpread(detectedSpreads: BitSet, index: Int, width: Int, height: Int): Boolean {
        val wasSpread = isSpread(detectedSpreads, index)
        detectedSpreads.set(index, width > height)
        return wasSpread != isSpread(detectedSpreads, index)
    }

    private fun slotForIndex(offset: Boolean, index: Int): Int = if (offset) {
        if (index == 0) 0 else (index + 1) / 2
    } else {
        index / 2
    }

    private fun slotStart(offset: Boolean, slot: Int): Int = if (offset) {
        if (slot == 0) 0 else slot * 2 - 1
    } else {
        slot * 2
    }

    @JvmStatic
    fun pairStart(doublePage: Boolean, offset: Boolean, detectedSpreads: BitSet, index: Int): Int {
        if (!doublePage || index < 0 || isSpread(detectedSpreads, index)) return index
        val start = slotStart(offset, slotForIndex(offset, index))
        return if (start != index && isSpread(detectedSpreads, start)) index else start
    }

    @JvmStatic
    fun pairSize(doublePage: Boolean, offset: Boolean, detectedSpreads: BitSet, size: Int, index: Int): Int {
        if (!doublePage || isSpread(detectedSpreads, index) || (offset && index == 0) ||
            index >= size - 1 || isSpread(detectedSpreads, index + 1)
        ) {
            return 1
        }
        return if (index == slotStart(offset, slotForIndex(offset, index))) 2 else 1
    }
}
