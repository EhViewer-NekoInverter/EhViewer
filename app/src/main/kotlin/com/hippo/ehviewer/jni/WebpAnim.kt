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
@file:Suppress("unused")

package com.hippo.ehviewer.jni

import android.graphics.Bitmap
import java.nio.ByteBuffer

external fun webpAnimCreate(buffer: ByteBuffer, size: IntArray): Long
external fun webpAnimNext(handle: Long, bitmap: Bitmap): Int
external fun webpAnimDestroy(handle: Long)
