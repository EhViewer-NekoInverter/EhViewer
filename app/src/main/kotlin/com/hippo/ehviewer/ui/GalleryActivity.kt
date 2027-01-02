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

import android.animation.ObjectAnimator
import android.annotation.SuppressLint
import android.app.assist.AssistContent
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.SeekBar
import android.widget.SeekBar.OnSeekBarChangeListener
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.animation.doOnEnd
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.hippo.ehviewer.BuildConfig
import com.hippo.ehviewer.DoublePageMode
import com.hippo.ehviewer.R
import com.hippo.ehviewer.Settings
import com.hippo.ehviewer.client.EhUrl
import com.hippo.ehviewer.client.data.GalleryInfo
import com.hippo.ehviewer.ui.reader.ArchiveGalleryProvider
import com.hippo.ehviewer.ui.reader.ArchivePasswordPrompt
import com.hippo.ehviewer.ui.reader.EhGalleryProvider
import com.hippo.ehviewer.ui.reader.GalleryImageActions
import com.hippo.ehviewer.ui.reader.GalleryMenuDialog
import com.hippo.ehviewer.ui.reader.GalleryProvider2
import com.hippo.ehviewer.widget.GalleryGuideView
import com.hippo.ehviewer.widget.GalleryHeader
import com.hippo.ehviewer.widget.ReversibleSeekBar
import com.hippo.glgallery.GalleryView
import com.hippo.glgallery.LayoutMode
import com.hippo.glgallery.SimpleAdapter
import com.hippo.glview.view.GLRootView
import com.hippo.util.getParcelableCompat
import com.hippo.util.getParcelableExtraCompat
import com.hippo.util.isAtLeastP
import com.hippo.util.launchIO
import com.hippo.util.withUIContext
import com.hippo.widget.ColorView
import com.hippo.yorozuya.AnimationUtils
import com.hippo.yorozuya.LayoutUtils
import com.hippo.yorozuya.MathUtils
import com.hippo.yorozuya.ResourcesUtils
import com.hippo.yorozuya.ViewUtils
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import rikka.core.res.isNight
import rikka.core.res.resolveColor

class GalleryActivity :
    EhActivity(),
    OnSeekBarChangeListener,
    GalleryView.Listener {
    private val imageActions = GalleryImageActions(this, { galleryProvider }, { galleryInfo })
    private var hideSliderJob: Job? = null
    private var action: String? = null
    private var uri: Uri? = null
    private var galleryInfo: GalleryInfo? = null
    private var page = 0
    private var gLRootView: GLRootView? = null
    private var galleryView: GalleryView? = null
    private var galleryProvider: GalleryProvider2? = null
    private var galleryAdapter: SimpleAdapter? = null
    private var archivePrompt: ArchivePasswordPrompt? = null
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
    private var autoTransferJob: Job? = null
    private var layoutMode = LayoutMode.LEFT_TO_RIGHT
    private var size = 0
    private var currentIndex = 0
    private var currentEndIndex = 0
    private var trackingSeekBar = false

    private val galleryDetailUrl: String?
        get() {
            val info = galleryInfo ?: return null
            val token = info.token ?: return null
            return EhUrl.getGalleryDetailUrl(info.gid, token, 0, false)
        }

    private fun createProvider(): GalleryProvider2? = when (action) {
        ACTION_EH -> galleryInfo?.let { EhGalleryProvider(it) }
        Intent.ACTION_VIEW -> uri?.let { openArchive(it) }
        else -> null
    }

    private fun openArchive(archiveUri: Uri): GalleryProvider2 {
        try {
            grantUriPermission(BuildConfig.APPLICATION_ID, archiveUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Exception) {
            Toast.makeText(this, R.string.error_reading_failed, Toast.LENGTH_SHORT).show()
        }
        val prompt = ArchivePasswordPrompt(this).also { archivePrompt = it }
        return ArchiveGalleryProvider(this, archiveUri, prompt.passwords)
    }

    private fun handleIntent(intent: Intent) {
        action = intent.action
        uri = intent.data
        galleryInfo = intent.getParcelableExtraCompat(KEY_GALLERY_INFO)
        page = intent.getIntExtra(KEY_PAGE, -1)
    }

    /** Starts [provider] in the background and shows the gallery once it is ready. */
    private fun startProvider(provider: GalleryProvider2, fromFirstPage: Boolean = false) {
        lifecycleScope.launchIO {
            provider.start()
            val ready = provider.awaitReady()
            val initialPage = if (ready && !fromFirstPage && currentIndex == 0 && page < 0) {
                provider.awaitStartPage()
            } else {
                0
            }
            withUIContext {
                if (ready) {
                    if (fromFirstPage) {
                        currentIndex = 0
                    } else if (currentIndex == 0) {
                        currentIndex = if (page >= 0) page else initialPage
                    }
                    setGallery()
                } else if (!isFinishing) {
                    Toast.makeText(this@GalleryActivity, R.string.error_reading_failed, Toast.LENGTH_SHORT).show()
                    finish()
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
        galleryProvider?.stop()
        setOrientation()
        galleryProvider = createProvider()
        galleryProvider?.let { startProvider(it, fromFirstPage = true) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_ACTION, action)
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
            handleIntent(intent)
        } else {
            action = savedInstanceState.getString(KEY_ACTION)
            uri = savedInstanceState.getParcelableCompat(KEY_URI)
            galleryInfo = savedInstanceState.getParcelableCompat(KEY_GALLERY_INFO)
            page = savedInstanceState.getInt(KEY_PAGE, -1)
            currentIndex = savedInstanceState.getInt(KEY_CURRENT_INDEX)
        }
        setOrientation()
        val provider = createProvider().also { galleryProvider = it }
        if (provider == null) {
            finish()
            return
        }
        initializeGallery()
        startProvider(provider)
    }

    private fun initializeGallery() {
        setContentView(R.layout.activity_gallery)
        gLRootView = findViewById(R.id.gl_root_view)
        val mask = findViewById<ColorView>(R.id.mask).also { maskView = it }
        clock = findViewById<View>(R.id.clock).apply { isVisible = Settings.showClock }
        progress = findViewById<TextView>(R.id.progress).apply { isVisible = Settings.showProgress }
        battery = findViewById<View>(R.id.battery).apply { isVisible = Settings.showBattery }
        val panel = findViewById<View>(R.id.seek_bar_panel).also { seekBarPanel = it }
        gLLoading = findViewById(R.id.gl_loading)
        leftText = panel.findViewById(R.id.left)
        rightText = panel.findViewById(R.id.right)
        seekBar = panel.findViewById<ReversibleSeekBar>(R.id.seek_bar).apply {
            setOnSeekBarChangeListener(this@GalleryActivity)
        }
        autoTransfer = panel.findViewById<ImageView>(R.id.auto_transfer).apply {
            setOnClickListener { autoTransfer() }
        }
        mask.setOnGenericMotionListener { _, event ->
            val gv = galleryView ?: return@setOnGenericMotionListener false
            if (event.action == MotionEvent.ACTION_SCROLL) {
                val scroll = event.getAxisValue(MotionEvent.AXIS_VSCROLL) * 300
                val isNext = scroll < 0.0f

                when (layoutMode) {
                    LayoutMode.RIGHT_TO_LEFT -> if (isNext) gv.pageLeft() else gv.pageRight()
                    LayoutMode.LEFT_TO_RIGHT -> if (isNext) gv.pageRight() else gv.pageLeft()
                    LayoutMode.TOP_TO_BOTTOM -> gv.onScroll(0f, -scroll, 0f, -scroll, 0f, -scroll)
                }
            }
            false
        }

        WindowCompat.setDecorFitsSystemWindows(window, false)
        val night = resources.configuration.isNight()
        insetsController = WindowCompat.getInsetsController(window, window.decorView).apply {
            if (Settings.readingFullscreen) {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.systemBars())
            } else {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
                show(WindowInsetsCompat.Type.systemBars())
            }
            isAppearanceLightStatusBars = !night
        }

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

        setScreenLightness(Settings.customScreenLightness, Settings.screenLightness)
        applyKeepScreenOn()

        if (Settings.guideGallery) {
            val mainLayout = ViewUtils.requireViewById(this, R.id.main) as FrameLayout
            mainLayout.addView(GalleryGuideView(this))
        }
    }

    private fun setGallery() {
        val provider = galleryProvider?.takeIf { it.isReady } ?: return
        val rootView = gLRootView ?: return
        archivePrompt?.dismiss()
        gLLoading?.isVisible = false
        rootView.isVisible = true
        // Get start page
        if (currentIndex == 0 && page >= 0) currentIndex = page
        currentEndIndex = currentIndex
        val adapter = GalleryAdapter(rootView, provider).also { galleryAdapter = it }
        val resources = resources
        val gv = GalleryView(
            context = this,
            adapter = adapter,
            listener = this,
            layoutMode = Settings.readingDirection,
            doublePageEnabled = DoublePageMode.isEnabled(Settings.doublePageMode, resources.configuration.orientation),
            doublePageOffset = Settings.doublePageOffset,
            scaleMode = Settings.pageScaling,
            startPosition = Settings.startPosition,
            startPage = currentIndex,
            backgroundColor = theme.resolveColor(android.R.attr.colorBackground),
            pagerInterval = LayoutUtils.dpToPx(this, Settings.pageInterval.toFloat()),
            scrollInterval = LayoutUtils.dpToPx(this, Settings.pageInterval.toFloat()),
            pageMinHeight = resources.getDimensionPixelOffset(R.dimen.gallery_page_min_height),
            pageInfoInterval = resources.getDimensionPixelOffset(R.dimen.gallery_page_info_interval),
            progressColor = ResourcesUtils.attrColor(this, androidx.appcompat.R.attr.colorPrimary),
            progressSize = resources.getDimensionPixelOffset(R.dimen.gallery_progress_size),
            pageTextColor = theme.resolveColor(android.R.attr.textColorSecondary),
            pageTextSize = resources.getDimensionPixelOffset(R.dimen.gallery_page_text_size),
            errorTextColor = getColor(R.color.red_500),
            errorTextSize = resources.getDimensionPixelOffset(R.dimen.gallery_error_text_size),
            emptyString = resources.getString(R.string.error_empty),
        )
        galleryView = gv
        rootView.contentPane = gv
        provider.listener = adapter
        provider.glRoot = rootView
        layoutMode = gv.layoutMode
        size = provider.size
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

    private fun applyKeepScreenOn() {
        if (Settings.keepScreenOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    /** Applies the reading options that were just stored in [Settings]. */
    private fun applyReadingSettings() {
        setOrientation()
        layoutMode = Settings.readingDirection
        val newLayoutMode = layoutMode
        galleryView?.apply {
            val pageInterval = LayoutUtils.dpToPx(this@GalleryActivity, Settings.pageInterval.toFloat())
            layoutMode = newLayoutMode
            setDoublePageOffset(Settings.doublePageOffset)
            setDoublePageEnabled(DoublePageMode.isEnabled(Settings.doublePageMode, resources.configuration.orientation))
            setScaleMode(Settings.pageScaling)
            setStartPosition(Settings.startPosition)
            setPagerInterval(pageInterval)
            setScrollInterval(pageInterval)
        }
        applyKeepScreenOn()
        clock?.isVisible = Settings.showClock
        progress?.isVisible = Settings.showProgress
        battery?.isVisible = Settings.showBattery
        setScreenLightness(Settings.customScreenLightness, Settings.screenLightness)
        updateSlider()
        updateProgress()
    }

    private fun pageTurn(isPrevious: Boolean) {
        val isRTL = layoutMode == LayoutMode.RIGHT_TO_LEFT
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
                    delay((Settings.turnPageInterval.coerceAtLeast(1) * 1000L).milliseconds)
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
        autoTransferJob = null
        gLRootView = null
        galleryView = null
        galleryAdapter?.clearUploader()
        galleryAdapter = null
        galleryProvider?.apply {
            listener = null
            stop()
        }
        galleryProvider = null
        hideSliderJob?.cancel()
        hideSliderJob = null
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
        val gv = galleryView ?: return super.onKeyDown(keyCode, event)

        val handled = when (keyCode) {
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
            KeyEvent.KEYCODE_DPAD_LEFT -> gv.pageLeft().let { true }
            KeyEvent.KEYCODE_DPAD_RIGHT -> gv.pageRight().let { true }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_MENU -> onTapMenuArea().let { true }
            else -> false
        }
        return handled || super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        val handled = when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_UP -> Settings.volumePage
            KeyEvent.KEYCODE_PAGE_UP,
            KeyEvent.KEYCODE_PAGE_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_SPACE,
            KeyEvent.KEYCODE_MENU,
            -> true
            else -> false
        }
        return handled || super.onKeyUp(keyCode, event)
    }

    @SuppressLint("SetTextI18n")
    private fun updateProgress() {
        val progress = progress
        if (size <= 0) {
            progress?.text = null
            return
        }
        if (currentEndIndex + 1 >= size && autoTransferJob != null) stopAutoTransfer()
        progress?.text = when {
            currentIndex < 0 -> null
            // Two pages are on screen, and the one that comes first is on the right when reading right to left
            currentEndIndex in currentIndex + 1 until size -> {
                val (first, last) = if (layoutMode == LayoutMode.RIGHT_TO_LEFT) currentEndIndex to currentIndex else currentIndex to currentEndIndex
                "${first + 1}-${last + 1}/$size"
            }
            else -> "${currentIndex + 1}/$size"
        }
    }

    @SuppressLint("SetTextI18n")
    private fun updateSlider() {
        val bar = seekBar ?: return
        val left = leftText ?: return
        val right = rightText ?: return
        if (size <= 0 || currentIndex < 0) return
        val isRtl = layoutMode == LayoutMode.RIGHT_TO_LEFT
        val start = if (isRtl) right else left
        val end = if (isRtl) left else right
        bar.setReverse(isRtl)
        bar.max = size - 1
        if (!trackingSeekBar) {
            start.text = (currentIndex + 1).toString()
            bar.progress = currentIndex
        }
        end.text = size.toString()
    }

    @SuppressLint("SetTextI18n")
    override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
        if (!fromUser) return
        val start = if (layoutMode == LayoutMode.RIGHT_TO_LEFT) rightText else leftText
        start?.text = (progress + 1).toString()
        galleryView?.setCurrentPage(progress)
    }

    override fun onStartTrackingTouch(seekBar: SeekBar) {
        trackingSeekBar = true
        hideSliderJob?.cancel()
    }

    override fun onStopTrackingTouch(seekBar: SeekBar) {
        trackingSeekBar = false
        hideSliderJob?.cancel()
        hideSliderJob = lifecycleScope.launch {
            delay(HIDE_SLIDER_DELAY.milliseconds)
            seekBarPanel?.let { hideSlider(it) }
        }
    }

    // The gallery view reports from the GL thread, everything below touches views on the main thread
    override fun onUpdateCurrentIndex(index: Int, endIndex: Int) {
        galleryProvider?.let { provider ->
            lifecycleScope.launchIO { provider.putStartPage(index) }
        }
        lifecycleScope.launch(Dispatchers.Main) {
            currentIndex = index
            currentEndIndex = endIndex
            updateSlider()
            updateProgress()
        }
    }

    override fun onTapSliderArea() {
        lifecycleScope.launch(Dispatchers.Main) { toggleSlider() }
    }

    override fun onTapMenuArea() {
        lifecycleScope.launch(Dispatchers.Main) { showMenu() }
    }

    override fun onTapErrorText(index: Int) {
        lifecycleScope.launch(Dispatchers.Main) { galleryProvider?.forceRequest(index) }
    }

    override fun onLongPressPage(index: Int) {
        lifecycleScope.launch(Dispatchers.Main) { showPageMenu(index) }
    }

    private fun toggleSlider() {
        val panel = seekBarPanel ?: return
        if (size <= 0 || currentIndex < 0) return
        hideSliderJob?.cancel()
        if (panel.isVisible) {
            hideSlider(panel)
        } else {
            showSlider(panel)
            hideSliderJob = lifecycleScope.launch {
                delay(HIDE_SLIDER_DELAY.milliseconds)
                seekBarPanel?.let { hideSlider(it) }
            }
        }
    }

    private fun showSlider(sliderPanel: View) {
        seekBarPanelAnimator?.cancel()
        sliderPanel.translationY = sliderPanel.height.toFloat()
        sliderPanel.isVisible = true
        seekBarPanelAnimator = ObjectAnimator.ofFloat(sliderPanel, "translationY", 0.0f).apply {
            duration = SLIDER_ANIMATION_DURING
            interpolator = AnimationUtils.fastSlowInterpolator
            addUpdateListener { seekBarPanel?.requestLayout() }
            doOnEnd { seekBarPanelAnimator = null }
            start()
        }
        if (Settings.readingFullscreen) insetsController?.show(WindowInsetsCompat.Type.systemBars())
    }

    private fun hideSlider(sliderPanel: View) {
        seekBarPanelAnimator?.cancel()
        seekBarPanelAnimator = ObjectAnimator.ofFloat(sliderPanel, "translationY", sliderPanel.height.toFloat()).apply {
            duration = SLIDER_ANIMATION_DURING
            interpolator = AnimationUtils.slowFastInterpolator
            addUpdateListener { seekBarPanel?.requestLayout() }
            doOnEnd {
                seekBarPanelAnimator = null
                seekBarPanel?.visibility = View.INVISIBLE
            }
            start()
        }
        if (Settings.readingFullscreen) insetsController?.hide(WindowInsetsCompat.Type.systemBars())
    }

    /**
     * @param lightness 0 - 200
     */
    private fun setScreenLightness(enable: Boolean, lightness: Int) {
        val mask = maskView ?: return
        val w = window
        val lp = w.attributes
        if (enable) {
            val clamped = lightness.coerceIn(0, 200)
            if (clamped > 100) {
                mask.setColor(0)
                // Avoid BRIGHTNESS_OVERRIDE_OFF,
                // screen may be off when lp.screenBrightness is 0.0f
                lp.screenBrightness = ((clamped - 100) / 100.0f).coerceAtLeast(0.01f)
            } else {
                mask.setColor(MathUtils.lerp(0xde, 0x00, clamped / 100.0f) shl 24)
                lp.screenBrightness = 0.01f
            }
        } else {
            mask.setColor(0)
            lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
        w.attributes = lp
    }

    private fun showMenu() {
        GalleryMenuDialog(this) { needsRecreate ->
            applyReadingSettings()
            if (needsRecreate) recreate()
        }.show()
    }

    private fun showPageMenu(page: Int) {
        val items = mutableListOf<Pair<CharSequence, () -> Unit>>(
            getString(R.string.page_menu_refresh) to {
                galleryProvider?.let {
                    it.removeCache(page)
                    it.forceRequest(page)
                }
            },
            getString(R.string.page_menu_share) to { imageActions.share(page) },
            getString(android.R.string.copy) to { imageActions.copy(page) },
            getString(R.string.page_menu_save) to { imageActions.save(page) },
            getString(R.string.page_menu_save_to) to { imageActions.saveTo(page) },
        )
        if (action == ACTION_EH && !Settings.getDownloadOriginImage(false)) {
            items += getString(R.string.page_menu_download_original) to { imageActions.saveOriginalTo(page) }
        }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.page_menu_title, page + 1))
            .setItems(items.map { it.first }.toTypedArray()) { _, which -> items[which].second() }
            .show()
    }

    override fun onProvideAssistContent(outContent: AssistContent) {
        super.onProvideAssistContent(outContent)
        galleryDetailUrl?.let {
            outContent.webUri = it.toUri()
        }
    }

    private inner class GalleryAdapter(glRoot: GLRootView, provider: GalleryProvider2) : SimpleAdapter(glRoot, provider) {
        override fun onDataChanged() {
            super.onDataChanged()
            galleryProvider?.let { provider ->
                lifecycleScope.launch(Dispatchers.Main) {
                    this@GalleryActivity.size = provider.size
                    updateSlider()
                    updateProgress()
                }
            }
        }
    }

    companion object {
        const val ACTION_EH = "eh"
        const val KEY_ACTION = "action"
        const val KEY_URI = "uri"
        const val KEY_GALLERY_INFO = "gallery_info"
        const val KEY_PAGE = "page"
        const val KEY_CURRENT_INDEX = "current_index"
        private const val SLIDER_ANIMATION_DURING: Long = 150
        private const val HIDE_SLIDER_DELAY: Long = 3000
    }
}
