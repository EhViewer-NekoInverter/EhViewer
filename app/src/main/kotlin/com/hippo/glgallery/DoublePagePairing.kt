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
package com.hippo.glgallery

import java.util.BitSet

internal object DoublePagePairing {
    fun isSpread(detectedSpreads: BitSet, index: Int): Boolean = index >= 0 && detectedSpreads[index]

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

    fun pairStart(doublePage: Boolean, offset: Boolean, detectedSpreads: BitSet, index: Int): Int {
        if (!doublePage || index < 0 || isSpread(detectedSpreads, index)) return index
        val start = slotStart(offset, slotForIndex(offset, index))
        return if (start != index && isSpread(detectedSpreads, start)) index else start
    }

    fun pairSize(doublePage: Boolean, offset: Boolean, detectedSpreads: BitSet, size: Int, index: Int): Int {
        if (!doublePage || isSpread(detectedSpreads, index) || (offset && index == 0) ||
            index >= size - 1 || isSpread(detectedSpreads, index + 1)
        ) {
            return 1
        }
        return if (index == slotStart(offset, slotForIndex(offset, index))) 2 else 1
    }
}
