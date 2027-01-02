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
package com.hippo.ehviewer.ui.reader

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Log
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.hippo.ehviewer.AppConfig
import com.hippo.ehviewer.BuildConfig
import com.hippo.ehviewer.R
import com.hippo.ehviewer.client.EhUrl
import com.hippo.ehviewer.client.data.GalleryInfo
import com.hippo.ehviewer.download.OriginalImageService
import com.hippo.ehviewer.ui.EhActivity
import com.hippo.unifile.UniFile
import com.hippo.util.ExceptionUtils
import com.hippo.util.isAtLeastQ
import com.hippo.util.isAtLeastT
import com.hippo.util.launchIO
import com.hippo.util.sendTo
import com.hippo.util.withUIContext
import com.hippo.yorozuya.FileUtils
import java.io.File
import java.io.IOException
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.withTimeoutOrNull

/** Shares, copies and saves single pages of the gallery that is being read. */
class GalleryImageActions(
    private val activity: ComponentActivity,
    private val provider: () -> GalleryProvider2?,
    private val galleryInfo: () -> GalleryInfo?,
) {
    private var savingPage = -1
    private var cacheFileName: String? = null
    private var originalPage = -1
    private var originalFilename: String? = null

    private val requestStoragePermission = activity.registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted && savingPage != -1) save(savingPage) else toast(R.string.error_cant_save_image)
        savingPage = -1
    }

    private val createDocument = activity.registerForActivityResult(
        ActivityResultContracts.CreateDocument("todo/todo"),
    ) { uri ->
        val cacheFile = File(AppConfig.externalTempDir.toString() + File.separator + cacheFileName)
        if (uri == null) {
            cacheFile.delete()
            return@registerForActivityResult
        }
        activity.lifecycleScope.launchIO {
            try {
                ParcelFileDescriptor.open(cacheFile, ParcelFileDescriptor.MODE_READ_ONLY).use { from ->
                    val output = activity.contentResolver.openFileDescriptor(uri, "w")
                        ?: throw IOException("Unable to open saved image")
                    output.use { from sendTo it }
                }
            } catch (e: IOException) {
                Log.e(TAG, "Error", e)
            } finally {
                activity.runOnUiThread {
                    Toast.makeText(activity, activity.getString(R.string.image_saved, uri.path), Toast.LENGTH_SHORT).show()
                }
            }
            cacheFile.delete()
        }
    }

    private val createOriginalDocument = activity.registerForActivityResult(
        ActivityResultContracts.CreateDocument("todo/todo"),
    ) { uri ->
        val page = originalPage
        val filename = originalFilename
        val info = galleryInfo()
        originalPage = -1
        originalFilename = null
        if (uri == null || page < 0 || filename == null || info == null) return@registerForActivityResult
        // Try to retain write access if the download outlives this activity.
        try {
            activity.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        } catch (e: SecurityException) {
            Log.w(TAG, "Unable to persist write access for the original image download", e)
        }
        // The progress and the result are told by notifications, so ask for the permission to show them
        if (isAtLeastT) (activity as? EhActivity)?.checkAndRequestNotificationPermission()
        OriginalImageService.start(activity, info, page, uri, filename)
        toast(R.string.start_download_original)
    }

    private fun toast(@StringRes text: Int) = Toast.makeText(activity, text, Toast.LENGTH_SHORT).show()

    private fun mimeTypeOf(filename: String): String = MimeTypeMap.getSingleton()
        .getMimeTypeFromExtension(MimeTypeMap.getFileExtensionFromUrl(filename))
        ?.takeIf { it.isNotEmpty() } ?: "image/jpeg"

    private fun fileUri(dir: File, filename: String) = FileProvider.getUriForFile(activity, "${BuildConfig.APPLICATION_ID}.fileprovider", File(dir, filename))

    /** Saves the page into [dir] and returns the name of the saved file. */
    private fun savePage(provider: GalleryProvider2, page: Int, dir: File?): String? {
        if (dir == null) {
            toast(R.string.error_cant_create_temp_file)
            return null
        }
        val filename = provider.save(page, UniFile.fromFile(dir), provider.getImageFilename(page))?.name
        if (filename == null) toast(R.string.error_cant_save_image)
        return filename
    }

    fun share(page: Int) {
        val provider = provider() ?: return
        val dir = AppConfig.externalTempDir
        val filename = savePage(provider, page, dir) ?: return
        val uri = fileUri(requireNotNull(dir), filename)
        val intent = Intent(Intent.ACTION_SEND).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            putExtra(Intent.EXTRA_STREAM, uri)
            galleryInfo()?.let { putExtra(Intent.EXTRA_TEXT, EhUrl.getGalleryDetailUrl(it.gid, it.token)) }
            setDataAndType(uri, mimeTypeOf(filename))
        }
        try {
            activity.startActivity(Intent.createChooser(intent, activity.getString(R.string.share_image)))
        } catch (e: Throwable) {
            ExceptionUtils.throwIfFatal(e)
            toast(R.string.error_cant_find_activity)
        }
    }

    @Suppress("UsePropertyAccessSyntax")
    fun copy(page: Int) {
        val provider = provider() ?: return
        val dir = AppConfig.externalCopyTempDir
        val filename = savePage(provider, page, dir) ?: return
        val uri = fileUri(requireNotNull(dir), filename)
        activity.getSystemService(ClipboardManager::class.java)?.let {
            it.setPrimaryClip(ClipData.newUri(activity.contentResolver, "ehviewer", uri))
            Toast.makeText(activity, activity.getString(R.string.copied_to_clipboard), Toast.LENGTH_SHORT).show()
        }
    }

    /** Saves the page into the pictures' directory. */
    fun save(page: Int) {
        val provider = provider() ?: return
        if (!isAtLeastQ &&
            ContextCompat.checkSelfPermission(activity, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            savingPage = page
            requestStoragePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            return
        }
        val filename = provider.getImageFilenameWithExtension(page)
        val realPath: String
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, filename)
            put(MediaStore.Images.Media.DATE_ADDED, System.currentTimeMillis())
            put(MediaStore.MediaColumns.MIME_TYPE, mimeTypeOf(filename))
            if (isAtLeastQ) {
                realPath = "${Environment.DIRECTORY_PICTURES}${File.separator}${AppConfig.APP_DIRNAME}"
                put(MediaStore.MediaColumns.RELATIVE_PATH, realPath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            } else {
                val path = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), AppConfig.APP_DIRNAME)
                realPath = path.toString()
                if (!FileUtils.ensureDirectory(path)) {
                    toast(R.string.error_cant_save_image)
                    return
                }
                put(MediaStore.MediaColumns.DATA, "$path${File.separator}$filename")
            }
        }
        val resolver = activity.contentResolver
        val imageUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        if (imageUri == null) {
            toast(R.string.error_cant_save_image)
            return
        }
        if (!provider.save(page, UniFile.fromMediaUri(activity, imageUri))) {
            try {
                resolver.delete(imageUri, null, null)
            } catch (e: Exception) {
                Log.e(TAG, "Error", e)
            }
            toast(R.string.error_cant_save_image)
            return
        }
        if (isAtLeastQ) {
            resolver.update(imageUri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        }
        Toast.makeText(activity, activity.getString(R.string.image_saved, "$realPath${File.separator}$filename"), Toast.LENGTH_SHORT).show()
    }

    /** Asks where to save the original image of the page, which is then downloaded in the background. */
    fun saveOriginalTo(page: Int) {
        val provider = provider() ?: return
        activity.lifecycleScope.launchIO {
            // The original may be of another type than the stored image, so its extension is looked up first
            val extension = withTimeoutOrNull(EXTENSION_TIMEOUT) { provider.getOriginalExtension(page) }
                ?: provider.getImageFilenameWithExtension(page).substringAfterLast('.', "").takeIf { it.isNotEmpty() }
                ?: "jpg"
            val filename = "${provider.getImageFilename(page)}.$extension"
            withUIContext {
                originalPage = page
                originalFilename = filename
                try {
                    createOriginalDocument.launch(filename)
                } catch (e: Throwable) {
                    ExceptionUtils.throwIfFatal(e)
                    toast(R.string.error_cant_find_activity)
                }
            }
        }
    }

    /** Lets the user pick where to save the page. */
    fun saveTo(page: Int) {
        activity.lifecycleScope.launchIO {
            val provider = provider() ?: return@launchIO
            val dir = AppConfig.externalTempDir
            if (dir == null) {
                withUIContext { toast(R.string.error_cant_create_temp_file) }
                return@launchIO
            }
            val filename = provider.save(page, UniFile.fromFile(dir), provider.getImageFilename(page))?.name
            if (filename == null) {
                withUIContext { toast(R.string.error_cant_save_image) }
                return@launchIO
            }
            cacheFileName = filename
            try {
                createDocument.launch(filename)
            } catch (e: Throwable) {
                ExceptionUtils.throwIfFatal(e)
                withUIContext { toast(R.string.error_cant_find_activity) }
            }
        }
    }

    private companion object {
        const val TAG = "GalleryImageActions"
        val EXTENSION_TIMEOUT = 8.seconds
    }
}
