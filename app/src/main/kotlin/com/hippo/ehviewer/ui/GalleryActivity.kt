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
package com.hippo.ehviewer.ui

import android.Manifest
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ObjectAnimator
import android.animation.ValueAnimator.AnimatorUpdateListener
import android.annotation.SuppressLint
import android.app.assist.AssistContent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.ParcelFileDescriptor.MODE_READ_ONLY
import android.provider.MediaStore
import android.text.TextUtils
import android.util.Log
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.MimeTypeMap
import android.widget.AdapterView
import android.widget.CompoundButton
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.SeekBar
import android.widget.SeekBar.OnSeekBarChangeListener
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.hippo.app.EditTextDialogBuilder
import com.hippo.ehviewer.AppConfig
import com.hippo.ehviewer.BuildConfig
import com.hippo.ehviewer.DoublePageMode
import com.hippo.ehviewer.R
import com.hippo.ehviewer.Settings
import com.hippo.ehviewer.client.EhUrl
import com.hippo.ehviewer.client.data.GalleryInfo
import com.hippo.ehviewer.gallery.ArchiveGalleryProvider
import com.hippo.ehviewer.gallery.EhGalleryProvider
import com.hippo.ehviewer.gallery.GalleryProvider2
import com.hippo.ehviewer.widget.GalleryGuideView
import com.hippo.ehviewer.widget.GalleryHeader
import com.hippo.ehviewer.widget.ReversibleSeekBar
import com.hippo.glgallery.GalleryProvider
import com.hippo.glgallery.GalleryView
import com.hippo.glgallery.SimpleAdapter
import com.hippo.glview.view.GLRootView
import com.hippo.unifile.UniFile
import com.hippo.util.ExceptionUtils
import com.hippo.util.getParcelableCompat
import com.hippo.util.getParcelableExtraCompat
import com.hippo.util.isAtLeastP
import com.hippo.util.isAtLeastQ
import com.hippo.util.launchIO
import com.hippo.util.sendTo
import com.hippo.util.withUIContext
import com.hippo.widget.ColorView
import com.hippo.yorozuya.AnimationUtils
import com.hippo.yorozuya.ConcurrentPool
import com.hippo.yorozuya.FileUtils
import com.hippo.yorozuya.LayoutUtils
import com.hippo.yorozuya.MathUtils
import com.hippo.yorozuya.ResourcesUtils
import com.hippo.yorozuya.SimpleHandler
import com.hippo.yorozuya.ViewUtils
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import rikka.core.res.isNight
import rikka.core.res.resolveColor

class GalleryActivity :
    EhActivity(),
    OnSeekBarChangeListener,
    GalleryView.Listener {
    private val requestStoragePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { result ->
        if (result && savingPage != -1) {
            saveImage(savingPage)
        } else {
            Toast.makeText(this, R.string.error_cant_save_image, Toast.LENGTH_SHORT).show()
        }
        savingPage = -1
    }
    private val saveImageToLauncher = registerForActivityResult(
        CreateDocument("todo/todo"),
    ) { uri ->
        if (uri != null) {
            val filepath = AppConfig.externalTempDir.toString() + File.separator + cacheFileName
            val cacheFile = File(filepath)
            lifecycleScope.launchIO {
                try {
                    ParcelFileDescriptor.open(cacheFile, MODE_READ_ONLY).use { from ->
                        val output = contentResolver.openFileDescriptor(uri, "w")
                            ?: throw IOException("Unable to open saved image")
                        output.use {
                            from sendTo it
                        }
                    }
                } catch (e: IOException) {
                    Log.e(TAG, "Error", e)
                } finally {
                    runOnUiThread {
                        Toast.makeText(
                            this@GalleryActivity,
                            getString(R.string.image_saved, uri.path),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
                cacheFile.delete()
            }
        }
    }
    private val hideSliderRunnable = Runnable {
        seekBarPanel?.let { hideSlider(it) }
    }
    private val hideSliderListener: AnimatorListenerAdapter = object : AnimatorListenerAdapter() {
        override fun onAnimationEnd(animation: Animator) {
            seekBarPanelAnimator = null
            seekBarPanel?.visibility = View.INVISIBLE
        }
    }
    private val updateSliderListener = AnimatorUpdateListener {
        seekBarPanel?.requestLayout()
    }
    private val showSliderListener: AnimatorListenerAdapter = object : AnimatorListenerAdapter() {
        override fun onAnimationEnd(animation: Animator) {
            seekBarPanelAnimator = null
        }
    }
    private val notifyTaskPool = ConcurrentPool<NotifyTask>(3)
    private var action: String? = null
    private var filename: String? = null
    private var uri: Uri? = null
    private var galleryInfo: GalleryInfo? = null
    private var page = 0
    private var cacheFileName: String? = null
    private var gLRootView: GLRootView? = null
    private var galleryView: GalleryView? = null
    private var galleryProvider: GalleryProvider2? = null
    private var galleryAdapter: GalleryAdapter? = null
    private var insetsController: WindowInsetsControllerCompat? = null
    private var maskView: ColorView? = null
    private var clock: View? = null
    private var progress: TextView? = null
    private var battery: View? = null
    private var seekBarPanel: View? = null
    private var gLLoading: View? = null
    private var leftText: TextView? = null
    private var rightText: TextView? = null
    private var seekBar: ReversibleSeekBar? = null
    private var autoTransfer: ImageView? = null
    private var seekBarPanelAnimator: ObjectAnimator? = null
    private var layoutMode = 0
    private var size = 0
    private var currentIndex = 0
    private var currentEndIndex = 0
    private var trackingSeekBar = false
    private var savingPage = -1
    private lateinit var builder: EditTextDialogBuilder
    private lateinit var dialog: AlertDialog
    private var dialogShown = false
    private var autoTransferJob: Job? = null
    private var turnPageIntervalVal = Settings.turnPageInterval

    private val galleryDetailUrl: String?
        get() {
            val info = galleryInfo ?: return null
            val token = info.token ?: return null
            return EhUrl.getGalleryDetailUrl(info.gid, token, 0, false)
        }

    private fun buildProvider(replace: Boolean = false) {
        setOrientation()
        galleryProvider?.let {
            if (replace) it.stop() else return
        }
        if (ACTION_EH == action) {
            galleryInfo?.let { galleryProvider = EhGalleryProvider(it) }
        } else if (Intent.ACTION_VIEW == action) {
            uri?.let { sourceUri ->
                try {
                    grantUriPermission(
                        BuildConfig.APPLICATION_ID,
                        sourceUri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                } catch (_: Exception) {
                    Toast.makeText(this, R.string.error_reading_failed, Toast.LENGTH_SHORT).show()
                }
                val continuation: AtomicReference<Continuation<String>?> = AtomicReference(null)
                galleryProvider = ArchiveGalleryProvider(
                    this,
                    sourceUri,
                    flow {
                        if (!dialogShown) {
                            withUIContext {
                                dialogShown = true
                                dialog.run {
                                    show()
                                    getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                                        val passwd = builder.text
                                        if (passwd.isEmpty()) {
                                            builder.setError(getString(R.string.passwd_cannot_be_empty))
                                        } else {
                                            continuation.getAndSet(null)?.resume(passwd)
                                        }
                                    }
                                    setOnCancelListener {
                                        finish()
                                    }
                                }
                            }
                        }
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val r = suspendCancellableCoroutine {
                                continuation.set(it)
                                it.invokeOnCancellation { dialog.dismiss() }
                            }
                            emit(r)
                            withUIContext {
                                builder.setError(getString(R.string.passwd_wrong))
                            }
                        }
                    },
                )
            }
        }
    }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        action = intent.action
        filename = intent.getStringExtra(KEY_FILENAME)
        uri = intent.data
        galleryInfo = intent.getParcelableExtraCompat(KEY_GALLERY_INFO)
        page = intent.getIntExtra(KEY_PAGE, -1)
    }

    private fun onInit() {
        handleIntent(intent)
        buildProvider()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
        buildProvider(true)
        galleryProvider?.let {
            lifecycleScope.launchIO {
                it.start()
                if (it.awaitReady()) {
                    withUIContext {
                        currentIndex = 0
                        setGallery()
                    }
                }
            }
        }
    }

    private fun onRestore(savedInstanceState: Bundle) {
        action = savedInstanceState.getString(KEY_ACTION)
        filename = savedInstanceState.getString(KEY_FILENAME)
        uri = savedInstanceState.getParcelableCompat(KEY_URI)
        galleryInfo = savedInstanceState.getParcelableCompat(KEY_GALLERY_INFO)
        page = savedInstanceState.getInt(KEY_PAGE, -1)
        currentIndex = savedInstanceState.getInt(KEY_CURRENT_INDEX)
        buildProvider()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_ACTION, action)
        outState.putString(KEY_FILENAME, filename)
        outState.putParcelable(KEY_URI, uri)
        if (galleryInfo != null) {
            outState.putParcelable(KEY_GALLERY_INFO, galleryInfo)
        }
        outState.putInt(KEY_PAGE, page)
        outState.putInt(KEY_CURRENT_INDEX, currentIndex)
    }

    override fun attachBaseContext(newBase: Context) {
        delegate.localNightMode = when (Settings.readTheme) {
            1 -> AppCompatDelegate.MODE_NIGHT_YES
            2 -> AppCompatDelegate.MODE_NIGHT_NO
            else -> Settings.theme
        }
        super.attachBaseContext(newBase)
    }

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        if (Settings.readingFullscreen) {
            window.addFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS)
        }
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            onInit()
        } else {
            onRestore(savedInstanceState)
        }
        builder = EditTextDialogBuilder(this, null, getString(R.string.archive_passwd))
        builder.setTitle(getString(R.string.archive_need_passwd))
        builder.setPositiveButton(getString(android.R.string.ok), null)
        dialog = builder.create()
        dialog.setCanceledOnTouchOutside(false)

        galleryProvider.let {
            if (it == null) {
                finish()
                return
            }
            initializeGallery()
            lifecycleScope.launchIO {
                it.start()
                if (it.awaitReady()) withUIContext { setGallery() }
            }
        }
    }

    private fun initializeGallery() {
        setContentView(R.layout.activity_gallery)
        gLRootView = ViewUtils.requireViewById(this, R.id.gl_root_view) as GLRootView
        maskView = ViewUtils.requireViewById(this, R.id.mask) as ColorView
        clock = ViewUtils.requireViewById(this, R.id.clock)
        progress = ViewUtils.requireViewById(this, R.id.progress) as TextView
        battery = ViewUtils.requireViewById(this, R.id.battery)
        seekBarPanel = ViewUtils.requireViewById(this, R.id.seek_bar_panel)
        gLLoading = ViewUtils.requireViewById(this, R.id.gl_loading)
        leftText = ViewUtils.requireViewById(seekBarPanel, R.id.left) as TextView
        rightText = ViewUtils.requireViewById(seekBarPanel, R.id.right) as TextView
        seekBar = ViewUtils.requireViewById(seekBarPanel, R.id.seek_bar) as ReversibleSeekBar
        autoTransfer = ViewUtils.requireViewById(seekBarPanel, R.id.auto_transfer) as ImageView
        clock!!.visibility = if (Settings.showClock) View.VISIBLE else View.GONE
        progress!!.visibility = if (Settings.showProgress) View.VISIBLE else View.GONE
        battery!!.visibility = if (Settings.showBattery) View.VISIBLE else View.GONE
        maskView!!.setOnGenericMotionListener { _: View?, event: MotionEvent ->
            if (galleryView == null) {
                return@setOnGenericMotionListener false
            }
            if (event.action == MotionEvent.ACTION_SCROLL) {
                val scroll = event.getAxisValue(MotionEvent.AXIS_VSCROLL) * 300
                val isNext = scroll < 0.0f

                when (layoutMode) {
                    GalleryView.LAYOUT_RIGHT_TO_LEFT -> {
                        galleryView?.run { if (isNext) pageLeft() else pageRight() }
                    }
                    GalleryView.LAYOUT_LEFT_TO_RIGHT -> {
                        galleryView?.run { if (isNext) pageRight() else pageLeft() }
                    }
                    GalleryView.LAYOUT_TOP_TO_BOTTOM -> {
                        galleryView?.onScroll(0f, -scroll, 0f, -scroll, 0f, -scroll)
                    }
                }
            }
            false
        }
        seekBar!!.setOnSeekBarChangeListener(this)
        autoTransfer!!.setOnClickListener { autoTransfer() }

        WindowCompat.setDecorFitsSystemWindows(window, false)
        insetsController = WindowCompat.getInsetsController(window, window.decorView)
        if (Settings.readingFullscreen) {
            insetsController!!.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            insetsController!!.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            insetsController!!.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
            insetsController!!.show(WindowInsetsCompat.Type.systemBars())
        }
        val night = resources.configuration.isNight()
        insetsController!!.isAppearanceLightStatusBars = !night

        // Cutout
        if (isAtLeastP) {
            window.attributes.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        val galleryHeader = findViewById<GalleryHeader>(R.id.gallery_header)
        ViewCompat.setOnApplyWindowInsetsListener(galleryHeader) { _: View?, insets: WindowInsetsCompat ->
            if (!Settings.readingFullscreen) {
                galleryHeader.setTopInsets(insets.getInsets(WindowInsetsCompat.Type.statusBars()).top)
            } else {
                galleryHeader.setDisplayCutout(insets.displayCutout)
            }
            insets
        }

        // Screen lightness
        setScreenLightness(Settings.customScreenLightness, Settings.screenLightness)

        // Update keep screen on
        if (Settings.keepScreenOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }

        // Guide
        if (Settings.guideGallery) {
            val mainLayout = ViewUtils.requireViewById(this, R.id.main) as FrameLayout
            mainLayout.addView(GalleryGuideView(this))
        }
    }

    private fun setGallery() {
        if (galleryProvider?.isReady != true) return

        // TODO: Not well place to call it
        dialog.dismiss()

        gLLoading?.visibility = View.GONE
        gLRootView?.visibility = View.VISIBLE
        // Get start page
        if (currentIndex == 0) currentIndex = if (page >= 0) page else galleryProvider!!.startPage
        currentEndIndex = currentIndex
        galleryAdapter = GalleryAdapter(gLRootView!!, galleryProvider!!)
        val resources = resources
        galleryView = GalleryView.Builder(this, galleryAdapter!!)
            .setListener(this)
            .setLayoutMode(Settings.readingDirection)
            .setDoublePageEnabled(DoublePageMode.isEnabled(Settings.doublePageMode, resources.configuration.orientation))
            .setDoublePageOffset(Settings.doublePageOffset)
            .setScaleMode(Settings.pageScaling)
            .setStartPosition(Settings.startPosition)
            .setStartPage(currentIndex)
            .setBackgroundColor(theme.resolveColor(android.R.attr.colorBackground))
            .setPagerInterval(LayoutUtils.dpToPx(this, Settings.pageInterval.toFloat()))
            .setScrollInterval(LayoutUtils.dpToPx(this, Settings.pageInterval.toFloat()))
            .setPageMinHeight(resources.getDimensionPixelOffset(R.dimen.gallery_page_min_height))
            .setPageInfoInterval(resources.getDimensionPixelOffset(R.dimen.gallery_page_info_interval))
            .setProgressColor(ResourcesUtils.attrColor(this, androidx.appcompat.R.attr.colorPrimary))
            .setProgressSize(resources.getDimensionPixelOffset(R.dimen.gallery_progress_size))
            .setPageTextColor(theme.resolveColor(android.R.attr.textColorSecondary))
            .setPageTextSize(resources.getDimensionPixelOffset(R.dimen.gallery_page_text_size))
            .setPageTextTypeface(Typeface.DEFAULT)
            .setErrorTextColor(this@GalleryActivity.getColor(R.color.red_500))
            .setErrorTextSize(resources.getDimensionPixelOffset(R.dimen.gallery_error_text_size))
            .setEmptyString(resources.getString(R.string.error_empty))
            .build()
        gLRootView!!.setContentPane(galleryView)
        galleryProvider!!.setListener(galleryAdapter)
        galleryProvider!!.setGLRoot(gLRootView!!)
        if (galleryView != null) {
            layoutMode = galleryView!!.layoutMode
        }
        size = galleryProvider!!.size
        updateSlider()
    }

    private fun setOrientation() {
        val targetOrientation = when (Settings.screenRotation) {
            1 -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            2 -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            3 -> ActivityInfo.SCREEN_ORIENTATION_SENSOR
            else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        if (requestedOrientation != targetOrientation) {
            requestedOrientation = targetOrientation
        }
    }

    private fun pageTurn(isPrevious: Boolean) {
        val isRTL = layoutMode == GalleryView.LAYOUT_RIGHT_TO_LEFT
        if (isPrevious xor isRTL) {
            galleryView?.pageLeft()
        } else {
            galleryView?.pageRight()
        }
    }

    private fun autoTransfer() {
        if (autoTransferJob == null && currentEndIndex + 1 < size) {
            startAutoTransfer()
        } else {
            stopAutoTransfer()
        }
    }

    private fun startAutoTransfer() {
        autoTransfer?.setImageResource(R.drawable.v_pause_x24)
        autoTransferJob = lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    delay(turnPageIntervalVal.coerceAtLeast(1) * 1000L)
                    pageTurn(false)
                }
            }
        }
    }

    private fun stopAutoTransfer() {
        autoTransfer?.setImageResource(R.drawable.v_play_x24)
        autoTransferJob?.cancel()
        autoTransferJob = null
    }

    override fun onDestroy() {
        super.onDestroy()
        autoTransferJob?.cancel()
        gLRootView = null
        galleryView = null
        if (galleryAdapter != null) {
            galleryAdapter!!.clearUploader()
            galleryAdapter = null
        }
        if (galleryProvider != null) {
            galleryProvider!!.setListener(null)
            galleryProvider!!.stop()
            galleryProvider = null
        }
        maskView = null
        clock = null
        progress = null
        battery = null
        seekBarPanel = null
        gLLoading = null
        leftText = null
        rightText = null
        seekBar = null
        autoTransfer = null
        autoTransferJob = null
        SimpleHandler.instance.removeCallbacks(hideSliderRunnable)
    }

    override fun onPause() {
        super.onPause()
        gLRootView?.onPause()
    }

    override fun onResume() {
        super.onResume()
        gLRootView?.onResume()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        galleryView?.setDoublePageEnabled(DoublePageMode.isEnabled(Settings.doublePageMode, newConfig.orientation))
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        galleryView ?: return super.onKeyDown(keyCode, event)

        return when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN -> {
                if (!Settings.volumePage) {
                    false
                } else {
                    val isPrevious = Settings.reverseVolumePage.xor(keyCode == KeyEvent.KEYCODE_VOLUME_UP)
                    val shouldTurn = event.repeatCount % (Settings.volumePageInterval + 1) == 0

                    if (shouldTurn) pageTurn(isPrevious)
                    true
                }
            }
            KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_DPAD_UP -> pageTurn(true).let { true }
            KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_DPAD_DOWN -> pageTurn(false).let { true }
            KeyEvent.KEYCODE_DPAD_LEFT -> galleryView!!.pageLeft().let { true }
            KeyEvent.KEYCODE_DPAD_RIGHT -> galleryView!!.pageRight().let { true }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_MENU -> {
                onTapMenuArea()
                true
            }
            else -> false
        } ||
            super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        // Check volume
        if (Settings.volumePage) {
            if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ||
                keyCode == KeyEvent.KEYCODE_VOLUME_UP
            ) {
                return true
            }
        }

        // Check keyboard and Dpad
        return if (keyCode == KeyEvent.KEYCODE_PAGE_UP ||
            keyCode == KeyEvent.KEYCODE_PAGE_DOWN ||
            keyCode == KeyEvent.KEYCODE_DPAD_LEFT ||
            keyCode == KeyEvent.KEYCODE_DPAD_UP ||
            keyCode == KeyEvent.KEYCODE_DPAD_RIGHT ||
            keyCode == KeyEvent.KEYCODE_DPAD_DOWN ||
            keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
            keyCode == KeyEvent.KEYCODE_SPACE ||
            keyCode == KeyEvent.KEYCODE_MENU
        ) {
            true
        } else {
            super.onKeyUp(keyCode, event)
        }
    }

    @SuppressLint("SetTextI18n")
    private fun updateProgress() {
        if (size > 0 && currentEndIndex + 1 >= size && autoTransferJob != null) {
            stopAutoTransfer()
        }
        progress?.text = if (size <= 0 || currentIndex < 0) {
            null
        } else if (currentEndIndex > currentIndex && currentEndIndex < size) {
            val first = if (layoutMode == GalleryView.LAYOUT_RIGHT_TO_LEFT) currentEndIndex else currentIndex
            val last = if (layoutMode == GalleryView.LAYOUT_RIGHT_TO_LEFT) currentIndex else currentEndIndex
            "${first + 1}-${last + 1}/$size"
        } else {
            "${currentIndex + 1}/$size"
        }
    }

    @SuppressLint("SetTextI18n")
    private fun updateSlider() {
        if (seekBar == null || rightText == null || leftText == null || size <= 0 || currentIndex < 0) {
            return
        }
        val start: TextView
        val end: TextView
        if (layoutMode == GalleryView.LAYOUT_RIGHT_TO_LEFT) {
            start = rightText!!
            end = leftText!!
            seekBar!!.setReverse(true)
        } else {
            start = leftText!!
            end = rightText!!
            seekBar!!.setReverse(false)
        }
        seekBar!!.max = size - 1
        if (!trackingSeekBar) {
            start.text = (currentIndex + 1).toString()
            seekBar!!.progress = currentIndex
        }
        end.text = size.toString()
    }

    @SuppressLint("SetTextI18n")
    override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
        val start = if (layoutMode == GalleryView.LAYOUT_RIGHT_TO_LEFT) {
            rightText
        } else {
            leftText
        }
        if (fromUser && null != start) {
            start.text = (progress + 1).toString()
        }
        if (fromUser && null != galleryView) {
            galleryView!!.setCurrentPage(progress)
        }
    }

    override fun onStartTrackingTouch(seekBar: SeekBar) {
        trackingSeekBar = true
        SimpleHandler.instance.removeCallbacks(hideSliderRunnable)
    }

    override fun onStopTrackingTouch(seekBar: SeekBar) {
        trackingSeekBar = false
        SimpleHandler.instance.postDelayed(hideSliderRunnable, HIDE_SLIDER_DELAY)
    }

    override fun onUpdateCurrentIndex(index: Int, endIndex: Int) {
        galleryProvider?.putStartPage(index)
        val task = notifyTaskPool.pop() ?: NotifyTask()
        task.setData(NOTIFY_KEY_CURRENT_INDEX, index, endIndex)
        SimpleHandler.instance.post(task)
    }

    override fun onTapSliderArea() {
        val task = notifyTaskPool.pop() ?: NotifyTask()
        task.setData(NOTIFY_KEY_TAP_SLIDER_AREA, 0)
        SimpleHandler.instance.post(task)
    }

    override fun onTapMenuArea() {
        val task = notifyTaskPool.pop() ?: NotifyTask()
        task.setData(NOTIFY_KEY_TAP_MENU_AREA, 0)
        SimpleHandler.instance.post(task)
    }

    override fun onTapErrorText(index: Int) {
        val task = notifyTaskPool.pop() ?: NotifyTask()
        task.setData(NOTIFY_KEY_TAP_ERROR_TEXT, index)
        SimpleHandler.instance.post(task)
    }

    override fun onLongPressPage(index: Int) {
        val task = notifyTaskPool.pop() ?: NotifyTask()
        task.setData(NOTIFY_KEY_LONG_PRESS_PAGE, index)
        SimpleHandler.instance.post(task)
    }

    private fun showSlider(sliderPanel: View) {
        if (null != seekBarPanelAnimator) {
            seekBarPanelAnimator!!.cancel()
            seekBarPanelAnimator = null
        }
        sliderPanel.translationY = sliderPanel.height.toFloat()
        sliderPanel.visibility = View.VISIBLE
        seekBarPanelAnimator = ObjectAnimator.ofFloat(sliderPanel, "translationY", 0.0f)
        seekBarPanelAnimator!!.duration = SLIDER_ANIMATION_DURING
        seekBarPanelAnimator!!.interpolator = AnimationUtils.fastSlowInterpolator
        seekBarPanelAnimator!!.addUpdateListener(updateSliderListener)
        seekBarPanelAnimator!!.addListener(showSliderListener)
        seekBarPanelAnimator!!.start()
        if (Settings.readingFullscreen) insetsController?.show(WindowInsetsCompat.Type.systemBars())
    }

    private fun hideSlider(sliderPanel: View) {
        if (null != seekBarPanelAnimator) {
            seekBarPanelAnimator!!.cancel()
            seekBarPanelAnimator = null
        }
        seekBarPanelAnimator =
            ObjectAnimator.ofFloat(sliderPanel, "translationY", sliderPanel.height.toFloat())
        seekBarPanelAnimator!!.duration = SLIDER_ANIMATION_DURING
        seekBarPanelAnimator!!.interpolator = AnimationUtils.slowFastInterpolator
        seekBarPanelAnimator!!.addUpdateListener(updateSliderListener)
        seekBarPanelAnimator!!.addListener(hideSliderListener)
        seekBarPanelAnimator!!.start()
        if (Settings.readingFullscreen) insetsController?.hide(WindowInsetsCompat.Type.systemBars())
    }

    /**
     * @param lightness 0 - 200
     */
    private fun setScreenLightness(enable: Boolean, lightness: Int) {
        var lightness = lightness
        if (null == maskView) {
            return
        }
        val w = window
        val lp = w.attributes
        if (enable) {
            lightness = MathUtils.clamp(lightness, 0, 200)
            if (lightness > 100) {
                maskView!!.setColor(0)
                // Avoid BRIGHTNESS_OVERRIDE_OFF,
                // screen may be off when lp.screenBrightness is 0.0f
                lp.screenBrightness = ((lightness - 100) / 100.0f).coerceAtLeast(0.01f)
            } else {
                maskView!!.setColor(MathUtils.lerp(0xde, 0x00, lightness / 100.0f) shl 24)
                lp.screenBrightness = 0.01f
            }
        } else {
            maskView!!.setColor(0)
            lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
        w.attributes = lp
    }

    private fun shareImage(page: Int) {
        if (null == galleryProvider) {
            return
        }
        val dir = AppConfig.externalTempDir
        if (null == dir) {
            Toast.makeText(this, R.string.error_cant_create_temp_file, Toast.LENGTH_SHORT).show()
            return
        }
        val file = galleryProvider!!.save(
            page,
            UniFile.fromFile(dir),
            galleryProvider!!.getImageFilename(page),
        )
        if (file == null) {
            Toast.makeText(this, R.string.error_cant_save_image, Toast.LENGTH_SHORT).show()
            return
        }
        val filename = file.name
        if (filename == null) {
            Toast.makeText(this, R.string.error_cant_save_image, Toast.LENGTH_SHORT).show()
            return
        }
        var mimeType = MimeTypeMap.getSingleton().getMimeTypeFromExtension(
            MimeTypeMap.getFileExtensionFromUrl(filename),
        )
        if (TextUtils.isEmpty(mimeType)) {
            mimeType = "image/jpeg"
        }
        val uri = FileProvider.getUriForFile(
            this,
            BuildConfig.APPLICATION_ID + ".fileprovider",
            File(dir, filename),
        )
        val intent = Intent()
        intent.action = Intent.ACTION_SEND
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        intent.putExtra(Intent.EXTRA_STREAM, uri)
        if (galleryInfo != null) {
            intent.putExtra(
                Intent.EXTRA_TEXT,
                EhUrl.getGalleryDetailUrl(galleryInfo!!.gid, galleryInfo!!.token),
            )
        }
        intent.setDataAndType(uri, mimeType)
        try {
            startActivity(Intent.createChooser(intent, getString(R.string.share_image)))
        } catch (e: Throwable) {
            ExceptionUtils.throwIfFatal(e)
            Toast.makeText(this, R.string.error_cant_find_activity, Toast.LENGTH_SHORT).show()
        }
    }

    private fun copyImage(page: Int) {
        if (null == galleryProvider) {
            return
        }
        val dir = AppConfig.externalCopyTempDir
        if (null == dir) {
            Toast.makeText(this, R.string.error_cant_create_temp_file, Toast.LENGTH_SHORT).show()
            return
        }
        val file = galleryProvider!!.save(
            page,
            UniFile.fromFile(dir),
            galleryProvider!!.getImageFilename(page),
        )
        if (file == null) {
            Toast.makeText(this, R.string.error_cant_save_image, Toast.LENGTH_SHORT).show()
            return
        }
        val filename = file.name
        if (filename == null) {
            Toast.makeText(this, R.string.error_cant_save_image, Toast.LENGTH_SHORT).show()
            return
        }
        val uri = FileProvider.getUriForFile(
            this,
            BuildConfig.APPLICATION_ID + ".fileprovider",
            File(dir, filename),
        )
        val clipboardManager = getSystemService(ClipboardManager::class.java)
        if (clipboardManager != null) {
            val clipData = ClipData.newUri(contentResolver, "ehviewer", uri)
            clipboardManager.setPrimaryClip(clipData)
            Toast.makeText(this, getString(R.string.copied_to_clipboard), Toast.LENGTH_SHORT).show()
        }
    }

    private fun saveImage(page: Int) {
        if (null == galleryProvider) {
            return
        }
        if (!isAtLeastQ &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.WRITE_EXTERNAL_STORAGE,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            savingPage = page
            requestStoragePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            return
        }
        val filename = galleryProvider!!.getImageFilenameWithExtension(page)
        var mimeType = MimeTypeMap.getSingleton().getMimeTypeFromExtension(
            MimeTypeMap.getFileExtensionFromUrl(filename),
        )
        if (TextUtils.isEmpty(mimeType)) {
            mimeType = "image/jpeg"
        }
        val realPath: String
        val resolver = contentResolver
        val values = ContentValues()
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, filename)
        values.put(MediaStore.Images.Media.DATE_ADDED, System.currentTimeMillis())
        values.put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
        if (isAtLeastQ) {
            values.put(
                MediaStore.MediaColumns.RELATIVE_PATH,
                Environment.DIRECTORY_PICTURES + File.separator + AppConfig.APP_DIRNAME,
            )
            values.put(MediaStore.MediaColumns.IS_PENDING, 1)
            realPath = Environment.DIRECTORY_PICTURES + File.separator + AppConfig.APP_DIRNAME
        } else {
            val path = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                AppConfig.APP_DIRNAME,
            )
            realPath = path.toString()
            if (!FileUtils.ensureDirectory(path)) {
                Toast.makeText(this, R.string.error_cant_save_image, Toast.LENGTH_SHORT).show()
                return
            }
            values.put(MediaStore.MediaColumns.DATA, path.toString() + File.separator + filename)
        }
        val imageUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        if (imageUri == null) {
            Toast.makeText(this, R.string.error_cant_save_image, Toast.LENGTH_SHORT).show()
            return
        }
        if (!galleryProvider!!.save(page, UniFile.fromMediaUri(this, imageUri))) {
            try {
                resolver.delete(imageUri, null, null)
            } catch (e: Exception) {
                Log.e(TAG, "Error", e)
            }
            Toast.makeText(this, R.string.error_cant_save_image, Toast.LENGTH_SHORT).show()
            return
        } else if (isAtLeastQ) {
            val contentValues = ContentValues()
            contentValues.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(imageUri, contentValues, null, null)
        }
        Toast.makeText(
            this,
            getString(R.string.image_saved, realPath + File.separator + filename),
            Toast.LENGTH_SHORT,
        ).show()
    }

    private fun saveImageTo(page: Int, original: Boolean = false) {
        lifecycleScope.launchIO {
            if (null == galleryProvider) {
                return@launchIO
            }
            val dir = AppConfig.externalTempDir
            if (null == dir) {
                withUIContext {
                    Toast.makeText(
                        this@GalleryActivity,
                        R.string.error_cant_create_temp_file,
                        Toast.LENGTH_SHORT,
                    ).show()
                }
                return@launchIO
            }
            val file = if (original) {
                withUIContext {
                    Toast.makeText(
                        this@GalleryActivity,
                        R.string.start_download_original,
                        Toast.LENGTH_SHORT,
                    ).show()
                }
                galleryProvider!!.downloadOriginal(
                    page,
                    UniFile.fromFile(dir),
                    galleryProvider!!.getImageFilename(page),
                )
            } else {
                galleryProvider!!.save(
                    page,
                    UniFile.fromFile(dir),
                    galleryProvider!!.getImageFilename(page),
                )
            }
            if (file == null) {
                withUIContext {
                    Toast.makeText(
                        this@GalleryActivity,
                        R.string.error_cant_save_image,
                        Toast.LENGTH_SHORT,
                    ).show()
                }
                return@launchIO
            }
            val filename = file.name
            if (filename == null) {
                withUIContext {
                    Toast.makeText(
                        this@GalleryActivity,
                        R.string.error_cant_save_image,
                        Toast.LENGTH_SHORT,
                    ).show()
                }
                return@launchIO
            }
            cacheFileName = filename
            try {
                saveImageToLauncher.launch(filename)
            } catch (e: Throwable) {
                ExceptionUtils.throwIfFatal(e)
                withUIContext {
                    Toast.makeText(
                        this@GalleryActivity,
                        R.string.error_cant_find_activity,
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
    }

    private fun showPageDialog(page: Int) {
        val resources = this@GalleryActivity.resources
        val builder = AlertDialog.Builder(this@GalleryActivity)
        builder.setTitle(resources.getString(R.string.page_menu_title, page + 1))
        val items = arrayListOf<CharSequence>(
            getString(R.string.page_menu_refresh),
            getString(R.string.page_menu_share),
            getString(android.R.string.copy),
            getString(R.string.page_menu_save),
            getString(R.string.page_menu_save_to),
        )
        if (ACTION_EH == action && !Settings.getDownloadOriginImage(false)) {
            items.add(getString(R.string.page_menu_download_original))
        }
        pageDialogListener(builder, items.toTypedArray(), page)
        builder.show()
    }

    private fun pageDialogListener(
        builder: AlertDialog.Builder,
        items: Array<CharSequence>,
        page: Int,
    ) {
        builder.setItems(items) { _: DialogInterface?, which: Int ->
            if (galleryProvider == null) {
                return@setItems
            }
            when (which) {
                0 -> {
                    galleryProvider!!.removeCache(page)
                    galleryProvider!!.forceRequest(page)
                }
                1 -> shareImage(page)
                2 -> copyImage(page)
                3 -> saveImage(page)
                4 -> saveImageTo(page)
                5 -> saveImageTo(page, true)
            }
        }
    }

    override fun onProvideAssistContent(outContent: AssistContent) {
        super.onProvideAssistContent(outContent)
        galleryDetailUrl?.let {
            outContent.webUri = it.toUri()
        }
    }

    @SuppressLint("InflateParams", "UseSwitchCompatOrMaterialCode")
    private inner class GalleryMenuHelper(context: Context?) : DialogInterface.OnClickListener {
        val view: View = LayoutInflater.from(context).inflate(R.layout.dialog_gallery_menu, null)
        private val screenRotation: Spinner = view.findViewById(R.id.screen_rotation)
        private val readingDirection: Spinner = view.findViewById(R.id.reading_direction)
        private val doublePage: Spinner = view.findViewById(R.id.double_page)
        private val doublePageOffset: Switch = view.findViewById(R.id.double_page_offset)
        private val scaleMode: Spinner = view.findViewById(R.id.page_scaling)
        private val startPosition: Spinner = view.findViewById(R.id.start_position)
        private val readTheme: Spinner = view.findViewById(R.id.read_theme)
        private val keepScreenOn: Switch = view.findViewById(R.id.keep_screen_on)
        private val showClock: Switch = view.findViewById(R.id.show_clock)
        private val showProgress: Switch = view.findViewById(R.id.show_progress)
        private val showBattery: Switch = view.findViewById(R.id.show_battery)
        private val pageInterval: SeekBar = view.findViewById(R.id.page_interval)
        private val turnPageInterval: SeekBar = view.findViewById(R.id.turn_page_interval)
        private val volumePage: Switch = view.findViewById(R.id.volume_page)
        private val volumePageInterval: SeekBar = view.findViewById(R.id.volume_page_interval)
        private val reverseVolumePage: Switch = view.findViewById(R.id.reverse_volume_page)
        private val readingFullscreen: Switch = view.findViewById(R.id.reading_fullscreen)
        private val customScreenLightness: Switch = view.findViewById(R.id.custom_screen_lightness)
        private val screenLightness: SeekBar = view.findViewById(R.id.screen_lightness)

        init {
            screenRotation.setSelection(Settings.screenRotation)
            readingDirection.setSelection(Settings.readingDirection)
            doublePage.setSelection(Settings.doublePageMode)
            doublePageOffset.isChecked = Settings.doublePageOffset
            scaleMode.setSelection(Settings.pageScaling)
            startPosition.setSelection(Settings.startPosition)
            val selectionListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    updateReadingOptionsVisibility()
                }

                override fun onNothingSelected(parent: AdapterView<*>?) {
                    updateReadingOptionsVisibility()
                }
            }
            readingDirection.onItemSelectedListener = selectionListener
            scaleMode.onItemSelectedListener = selectionListener
            doublePage.onItemSelectedListener = selectionListener
            updateReadingOptionsVisibility()
            readTheme.setSelection(Settings.readTheme)
            keepScreenOn.isChecked = Settings.keepScreenOn
            showClock.isChecked = Settings.showClock
            showProgress.isChecked = Settings.showProgress
            showBattery.isChecked = Settings.showBattery
            pageInterval.progress = Settings.pageInterval
            turnPageInterval.progress = Settings.turnPageInterval - 1
            volumePage.isChecked = Settings.volumePage
            volumePage.setOnCheckedChangeListener { _: CompoundButton?, isChecked: Boolean ->
                (volumePageInterval.parent as? ViewGroup)?.visibility = if (isChecked) View.VISIBLE else View.GONE
                reverseVolumePage.visibility = if (isChecked) View.VISIBLE else View.GONE
            }
            (volumePageInterval.parent as? ViewGroup)?.visibility = if (Settings.volumePage) View.VISIBLE else View.GONE
            volumePageInterval.progress = Settings.volumePageInterval
            reverseVolumePage.visibility = if (Settings.volumePage) View.VISIBLE else View.GONE
            reverseVolumePage.isChecked = Settings.reverseVolumePage
            readingFullscreen.isChecked = Settings.readingFullscreen
            customScreenLightness.isChecked = Settings.customScreenLightness
            customScreenLightness.setOnCheckedChangeListener { _: CompoundButton?, isChecked: Boolean ->
                screenLightness.visibility = if (isChecked) View.VISIBLE else View.GONE
            }
            screenLightness.progress = Settings.screenLightness
            screenLightness.visibility = if (Settings.customScreenLightness) View.VISIBLE else View.GONE
        }

        private fun updateReadingOptionsVisibility() {
            val horizontal = readingDirection.selectedItemPosition != GalleryView.LAYOUT_TOP_TO_BOTTOM
            (doublePage.parent as? View)?.isVisible = horizontal
            doublePageOffset.isVisible = horizontal && doublePage.selectedItemPosition != DoublePageMode.NEVER
            (scaleMode.parent as? View)?.isVisible = horizontal
            (startPosition.parent as? View)?.isVisible =
                horizontal && scaleMode.selectedItemPosition != GalleryView.SCALE_FIT
        }

        override fun onClick(dialog: DialogInterface, which: Int) {
            if (galleryView == null) {
                return
            }
            val screenRotation = screenRotation.selectedItemPosition
            val layoutMode = GalleryView.sanitizeLayoutMode(readingDirection.selectedItemPosition)
            val doublePageMode = DoublePageMode.sanitize(doublePage.selectedItemPosition)
            val doublePageOffset = doublePageOffset.isChecked
            val scaleMode = GalleryView.sanitizeScaleMode(scaleMode.selectedItemPosition)
            val startPosition =
                GalleryView.sanitizeStartPosition(startPosition.selectedItemPosition)
            val readTheme = readTheme.selectedItemPosition
            val keepScreenOn = keepScreenOn.isChecked
            val showClock = showClock.isChecked
            val showProgress = showProgress.isChecked
            val showBattery = showBattery.isChecked
            val pageInterval = pageInterval.progress
            val turnPageInterval = turnPageInterval.progress + 1
            val volumePage = volumePage.isChecked
            val volumePageInterval = volumePageInterval.progress
            val reverseVolumePage = reverseVolumePage.isChecked
            val readingFullscreen = readingFullscreen.isChecked
            val customScreenLightness = customScreenLightness.isChecked
            val screenLightness = screenLightness.progress
            val oldReadingFullscreen = Settings.readingFullscreen
            val oldReadTheme = Settings.readTheme
            Settings.putScreenRotation(screenRotation)
            Settings.putReadingDirection(layoutMode)
            Settings.putDoublePageMode(doublePageMode)
            Settings.putDoublePageOffset(doublePageOffset)
            Settings.putPageScaling(scaleMode)
            Settings.putStartPosition(startPosition)
            Settings.putReadTheme(readTheme)
            Settings.putKeepScreenOn(keepScreenOn)
            Settings.putShowClock(showClock)
            Settings.putShowProgress(showProgress)
            Settings.putShowBattery(showBattery)
            Settings.putPageInterval(pageInterval)
            Settings.putTurnPageInterval(turnPageInterval)
            Settings.putVolumePage(volumePage)
            Settings.putVolumePageInterval(volumePageInterval)
            Settings.putReverseVolumePage(reverseVolumePage)
            Settings.putReadingFullscreen(readingFullscreen)
            Settings.putCustomScreenLightness(customScreenLightness)
            Settings.putScreenLightness(screenLightness)
            requestedOrientation = when (screenRotation) {
                0 -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                1 -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                2 -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                3 -> ActivityInfo.SCREEN_ORIENTATION_SENSOR
                else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
            galleryView!!.layoutMode = layoutMode
            galleryView!!.setDoublePageOffset(doublePageOffset)
            galleryView!!.setDoublePageEnabled(DoublePageMode.isEnabled(doublePageMode, resources.configuration.orientation))
            galleryView!!.setScaleMode(scaleMode)
            galleryView!!.setStartPosition(startPosition)
            if (keepScreenOn) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            clock?.visibility = if (showClock) View.VISIBLE else View.GONE
            progress?.visibility = if (showProgress) View.VISIBLE else View.GONE
            battery?.visibility = if (showBattery) View.VISIBLE else View.GONE
            val pageIntervalPixels = LayoutUtils.dpToPx(this@GalleryActivity, pageInterval.toFloat())
            galleryView!!.setPagerInterval(pageIntervalPixels)
            galleryView!!.setScrollInterval(pageIntervalPixels)
            turnPageIntervalVal = turnPageInterval
            setScreenLightness(customScreenLightness, screenLightness)
            // Update slider
            this@GalleryActivity.layoutMode = layoutMode
            updateSlider()
            updateProgress()
            if (oldReadingFullscreen != readingFullscreen || oldReadTheme != readTheme) {
                recreate()
            }
        }
    }

    private inner class NotifyTask : Runnable {
        private var key = 0
        private var value = 0
        private var endIndex = 0

        fun setData(key: Int, value: Int, endIndex: Int = value) {
            this.key = key
            this.value = value
            this.endIndex = endIndex
        }

        private fun onTapMenuArea() {
            val builder = AlertDialog.Builder(this@GalleryActivity)
            val helper = GalleryMenuHelper(builder.context)
            builder.setTitle(R.string.gallery_menu_title)
                .setView(helper.view)
                .setPositiveButton(android.R.string.ok, helper).show()
        }

        private fun onTapSliderArea() {
            if (seekBarPanel == null || size <= 0 || currentIndex < 0) {
                return
            }
            SimpleHandler.instance.removeCallbacks(hideSliderRunnable)
            if (seekBarPanel!!.isVisible) {
                hideSlider(seekBarPanel!!)
            } else {
                showSlider(seekBarPanel!!)
                SimpleHandler.instance.postDelayed(hideSliderRunnable, HIDE_SLIDER_DELAY)
            }
        }

        private fun onTapErrorText(index: Int) {
            if (galleryProvider != null) {
                galleryProvider!!.forceRequest(index)
            }
        }

        private fun onLongPressPage(index: Int) {
            showPageDialog(index)
        }

        override fun run() {
            when (key) {
                NOTIFY_KEY_LAYOUT_MODE -> {
                    layoutMode = value
                    updateSlider()
                    updateProgress()
                }
                NOTIFY_KEY_SIZE -> {
                    size = value
                    updateSlider()
                    updateProgress()
                }
                NOTIFY_KEY_CURRENT_INDEX -> {
                    currentIndex = value
                    currentEndIndex = endIndex
                    updateSlider()
                    updateProgress()
                }
                NOTIFY_KEY_TAP_MENU_AREA -> onTapMenuArea()
                NOTIFY_KEY_TAP_SLIDER_AREA -> onTapSliderArea()
                NOTIFY_KEY_TAP_ERROR_TEXT -> onTapErrorText(value)
                NOTIFY_KEY_LONG_PRESS_PAGE -> onLongPressPage(value)
            }
            notifyTaskPool.push(this)
        }
    }

    private inner class GalleryAdapter(glRootView: GLRootView, provider: GalleryProvider) : SimpleAdapter(glRootView, provider) {
        override fun onDataChanged() {
            super.onDataChanged()
            if (galleryProvider != null) {
                val size = galleryProvider!!.size
                val task = notifyTaskPool.pop() ?: NotifyTask()
                task.setData(NOTIFY_KEY_SIZE, size)
                SimpleHandler.instance.post(task)
            }
        }
    }

    companion object {
        private val TAG = GalleryActivity::class.java.simpleName
        const val ACTION_EH = "eh"
        const val KEY_ACTION = "action"
        const val KEY_FILENAME = "filename"
        const val KEY_URI = "uri"
        const val KEY_GALLERY_INFO = "gallery_info"
        const val KEY_PAGE = "page"
        const val KEY_CURRENT_INDEX = "current_index"
        private const val SLIDER_ANIMATION_DURING: Long = 150
        private const val HIDE_SLIDER_DELAY: Long = 3000
        private const val NOTIFY_KEY_LAYOUT_MODE = 0
        private const val NOTIFY_KEY_SIZE = 1
        private const val NOTIFY_KEY_CURRENT_INDEX = 2
        private const val NOTIFY_KEY_TAP_SLIDER_AREA = 3
        private const val NOTIFY_KEY_TAP_MENU_AREA = 4
        private const val NOTIFY_KEY_TAP_ERROR_TEXT = 5
        private const val NOTIFY_KEY_LONG_PRESS_PAGE = 6
    }
}
