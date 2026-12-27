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
package com.hippo.ehviewer.coil

import coil3.ImageLoader
import coil3.asImage
import coil3.decode.ByteBufferMetadata
import coil3.decode.ContentMetadata
import coil3.decode.DecodeResult
import coil3.decode.DecodeUtils
import coil3.decode.Decoder
import coil3.decode.ImageSource
import coil3.fetch.SourceFetchResult
import coil3.gif.isAnimatedWebP
import coil3.request.Options
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import okio.FileSystem

/** Plays animated WebP on the Android versions before 9, whose platform decoder only reads the first frame. */
class AnimatedWebPDecoder(private val source: ByteBuffer) : Decoder {
    override suspend fun decode(): DecodeResult {
        // The native decoder reads from a direct buffer, and makes its own copy of the data
        val direct = if (source.isDirect) {
            source
        } else {
            ByteBuffer.allocateDirect(source.remaining()).apply {
                put(source.duplicate())
                flip()
            }
        }
        val drawable = checkNotNull(AnimatedWebPDrawable.create(direct)) { "Can't decode animated WebP" }
        return DecodeResult(drawable.asImage(), false)
    }

    object Factory : Decoder.Factory {
        override fun create(result: SourceFetchResult, options: Options, imageLoader: ImageLoader): Decoder? = if (DecodeUtils.isAnimatedWebP(result.source.source())) {
            result.source.toByteBufferOrNull()?.let { AnimatedWebPDecoder(it) }
        } else {
            null
        }
    }
}

private fun ImageSource.toByteBufferOrNull(): ByteBuffer? {
    if (fileSystem === FileSystem.SYSTEM) {
        fileOrNull()?.let { return it.toFile().inputStream().mapReadOnly() }
    }
    return when (val metadata = metadata) {
        is ContentMetadata -> metadata.assetFileDescriptor.createInputStream().mapReadOnly()
        is ByteBufferMetadata -> metadata.byteBuffer
        else -> null
    }
}

private fun FileInputStream.mapReadOnly(): ByteBuffer = channel.use { it.map(FileChannel.MapMode.READ_ONLY, 0, it.size()) }
