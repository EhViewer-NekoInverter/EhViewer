/*
 * Copyright 2023 Tarsin Norbin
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
package com.hippo.ehviewer.ui.reader

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Log
import com.hippo.ehviewer.GetText
import com.hippo.ehviewer.R
import com.hippo.ehviewer.Settings
import com.hippo.ehviewer.jni.closeArchive
import com.hippo.ehviewer.jni.extractToByteBuffer
import com.hippo.ehviewer.jni.extractToFd
import com.hippo.ehviewer.jni.getFilename
import com.hippo.ehviewer.jni.needPassword
import com.hippo.ehviewer.jni.openArchive
import com.hippo.ehviewer.jni.providePassword
import com.hippo.ehviewer.jni.releaseByteBuffer
import com.hippo.image.ByteBufferSource
import com.hippo.image.Image
import com.hippo.unifile.UniFile
import com.hippo.yorozuya.FileUtils
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

class ArchiveGalleryProvider(context: Context, private val uri: Uri, passwdFlow: Flow<String>) :
    GalleryProvider2(),
    CoroutineScope {
    override val coroutineContext = Dispatchers.IO + Job()
    private var pfd: ParcelFileDescriptor? = null
    private val hostJob = launch(start = CoroutineStart.LAZY) {
        Log.d(DEBUG_TAG, "Open archive $uri")
        val descriptor = context.contentResolver.openFileDescriptor(uri, "r")
            ?: throw IllegalStateException("Can't open archive")
        pfd = descriptor
        size = openArchive(descriptor.fd, descriptor.statSize, true)
        if (size == 0) {
            return@launch
        }
        if (needPassword()) {
            Settings.archivePasswds?.forEach {
                if (providePassword(it)) return@launch
            }
            passwdFlow.collect {
                if (providePassword(it)) {
                    Settings.putPasswdToArchivePasswds(it)
                    currentCoroutineContext().cancel()
                }
            }
        }
    }

    override var size = -1
        private set

    override val isReady: Boolean get() = size != -1

    override fun start() {
        hostJob.start()
    }

    override fun stop() {
        cancel()
        // Native openArchive can't be canceled; unmapping under it causes SIGSEGV
        // A cancelling job reports isActive == false, so wait on isCompleted instead
        if (!hostJob.isCompleted) runBlocking { hostJob.join() }
        closeArchive()
        pfd?.close()
        pfd = null
        Log.d(DEBUG_TAG, "Close archive $uri successfully!")
        super.stop()
    }

    private val jobs = ConcurrentHashMap<Int, Job>()

    // First used once the archive is open, when size is known
    private val workerMutexes by lazy { List(size) { Mutex() } }
    private val semaphore = Semaphore(4)

    override fun onRequest(index: Int) {
        notifyPageWait(index)
        jobs.compute(index) { _, current ->
            if (current?.isActive == true) {
                current
            } else {
                launch {
                    workerMutexes[index].withLock {
                        semaphore.withPermit { doRealWork(index) }
                    }
                }
            }
        }
    }

    private suspend fun doRealWork(index: Int) {
        val buffer = extractToByteBuffer(index) ?: return
        check(buffer.isDirect)
        val src = object : ByteBufferSource {
            override val source: ByteBuffer = buffer
            override fun close() {
                releaseByteBuffer(buffer)
            }
        }
        // Decoding takes over the source on success and closes it on failure
        try {
            currentCoroutineContext().ensureActive()
        } catch (e: CancellationException) {
            src.close()
            throw e
        }
        val image = Image.decode(src) ?: return notifyPageFailed(index, GetText.getString(R.string.error_decoding_failed))
        try {
            currentCoroutineContext().ensureActive()
        } catch (e: CancellationException) {
            image.recycle()
            throw e
        }
        notifyPageSucceed(index, image)
    }

    override fun onForceRequest(index: Int) = onRequest(index)

    override suspend fun awaitReady(): Boolean {
        hostJob.join()
        return size != -1
    }

    override fun onCancelRequest(index: Int) {
        jobs[index]?.cancel()
    }

    override fun getImageFilename(index: Int): String = checkNotNull(FileUtils.nameWithoutExtension(getImageFilenameWithExtension(index)))

    override fun getImageFilenameWithExtension(index: Int): String = FileUtils.sanitizeFilename(getFilename(index))

    override fun save(index: Int, file: UniFile) = runCatching {
        file.openFileDescriptor("w").use {
            val extracted = extractToFd(index, it.fd)
            runCatching { it.fileDescriptor.sync() }.onFailure { error -> Log.w(DEBUG_TAG, "Unable to sync extracted image", error) }
            extracted
        }
    }.getOrElse {
        Log.e(DEBUG_TAG, "Error", it)
        false
    }

    override fun save(index: Int, dir: UniFile, filename: String): UniFile? {
        val extension = FileUtils.extensionOf(getImageFilenameWithExtension(index))
        val dst = dir.subFile(if (extension != null) "$filename.$extension" else filename) ?: return null
        save(index, dst)
        return dst
    }

    override fun preloadPages(pages: List<Int>, pair: Pair<Int, Int>) {}
}

private const val DEBUG_TAG = "ArchiveGalleryProvider"
