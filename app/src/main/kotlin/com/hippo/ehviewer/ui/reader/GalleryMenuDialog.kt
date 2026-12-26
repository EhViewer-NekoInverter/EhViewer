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

import android.annotation.SuppressLint
import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.Switch
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import com.hippo.ehviewer.DoublePageMode
import com.hippo.ehviewer.R
import com.hippo.ehviewer.Settings
import com.hippo.glgallery.LayoutMode
import com.hippo.glgallery.ScaleMode
import com.hippo.glgallery.StartPosition
import com.hippo.glgallery.enumOf

/**
 * The reading options dialog. Confirming it stores the options in [Settings] and calls [onApplied];
 * its parameter tells whether the activity has to be recreated for the change to take effect.
 */
@SuppressLint("InflateParams", "UseSwitchCompatOrMaterialCode")
class GalleryMenuDialog(private val context: Context, private val onApplied: (recreate: Boolean) -> Unit) {
    private val view: View = LayoutInflater.from(context).inflate(R.layout.dialog_gallery_menu, null)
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
        readingDirection.setSelection(Settings.readingDirection.ordinal)
        doublePage.setSelection(Settings.doublePageMode)
        doublePageOffset.isChecked = Settings.doublePageOffset
        scaleMode.setSelection(Settings.pageScaling.ordinal)
        startPosition.setSelection(Settings.startPosition.ordinal)
        val selectionListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) = updateReadingOptionsVisibility()

            override fun onNothingSelected(parent: AdapterView<*>?) = updateReadingOptionsVisibility()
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
        volumePage.setOnCheckedChangeListener { _, isChecked -> updateVolumePageVisibility(isChecked) }
        updateVolumePageVisibility(Settings.volumePage)
        volumePageInterval.progress = Settings.volumePageInterval
        reverseVolumePage.isChecked = Settings.reverseVolumePage
        readingFullscreen.isChecked = Settings.readingFullscreen
        customScreenLightness.isChecked = Settings.customScreenLightness
        customScreenLightness.setOnCheckedChangeListener { _, isChecked -> screenLightness.isVisible = isChecked }
        screenLightness.progress = Settings.screenLightness
        screenLightness.isVisible = Settings.customScreenLightness
    }

    fun show() {
        AlertDialog.Builder(context)
            .setTitle(R.string.gallery_menu_title)
            .setView(view)
            .setPositiveButton(android.R.string.ok) { _, _ -> apply() }
            .show()
    }

    private fun updateVolumePageVisibility(visible: Boolean) {
        (volumePageInterval.parent as? ViewGroup)?.isVisible = visible
        reverseVolumePage.isVisible = visible
    }

    private fun updateReadingOptionsVisibility() {
        val horizontal = readingDirection.selectedItemPosition != LayoutMode.TOP_TO_BOTTOM.ordinal
        (doublePage.parent as? View)?.isVisible = horizontal
        doublePageOffset.isVisible = horizontal && doublePage.selectedItemPosition != DoublePageMode.NEVER
        (scaleMode.parent as? View)?.isVisible = horizontal
        (startPosition.parent as? View)?.isVisible = horizontal && scaleMode.selectedItemPosition != ScaleMode.FIT.ordinal
    }

    private fun apply() {
        val oldReadingFullscreen = Settings.readingFullscreen
        val oldReadTheme = Settings.readTheme
        Settings.putScreenRotation(screenRotation.selectedItemPosition)
        Settings.putReadingDirection(enumOf(readingDirection.selectedItemPosition, LayoutMode.LEFT_TO_RIGHT))
        Settings.putDoublePageMode(DoublePageMode.sanitize(doublePage.selectedItemPosition))
        Settings.putDoublePageOffset(doublePageOffset.isChecked)
        Settings.putPageScaling(enumOf(scaleMode.selectedItemPosition, ScaleMode.FIT))
        Settings.putStartPosition(enumOf(startPosition.selectedItemPosition, StartPosition.TOP_LEFT))
        Settings.putReadTheme(readTheme.selectedItemPosition)
        Settings.putKeepScreenOn(keepScreenOn.isChecked)
        Settings.putShowClock(showClock.isChecked)
        Settings.putShowProgress(showProgress.isChecked)
        Settings.putShowBattery(showBattery.isChecked)
        Settings.putPageInterval(pageInterval.progress)
        Settings.putTurnPageInterval(turnPageInterval.progress + 1)
        Settings.putVolumePage(volumePage.isChecked)
        Settings.putVolumePageInterval(volumePageInterval.progress)
        Settings.putReverseVolumePage(reverseVolumePage.isChecked)
        Settings.putReadingFullscreen(readingFullscreen.isChecked)
        Settings.putCustomScreenLightness(customScreenLightness.isChecked)
        Settings.putScreenLightness(screenLightness.progress)
        onApplied(oldReadingFullscreen != Settings.readingFullscreen || oldReadTheme != Settings.readTheme)
    }
}
