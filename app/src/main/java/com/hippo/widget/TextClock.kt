/*
 * Copyright (C) 2014 Hippo Seven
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

package com.hippo.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.SystemClock
import android.provider.Settings
import android.text.format.DateFormat
import android.util.AttributeSet
import android.view.ViewDebug.ExportedProperty
import androidx.appcompat.widget.AppCompatTextView
import java.util.Calendar
import java.util.TimeZone

class TextClock @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null, defStyle: Int = 0) :
    AppCompatTextView(context, attrs, defStyle) {
    private var format12: CharSequence? = DEFAULT_FORMAT_12_HOUR
    private var format24: CharSequence? = DEFAULT_FORMAT_24_HOUR

    @field:ExportedProperty
    private var format: CharSequence? = null

    @field:ExportedProperty
    private var hasSeconds = false
    private var attached = false
    private lateinit var time: Calendar
    private var timeZoneId: String? = TimeZone.getDefault().id

    private val intentReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (timeZoneId == null && intent.action == Intent.ACTION_TIMEZONE_CHANGED) {
                createTime(intent.getStringExtra("time-zone"))
            }
            onTimeChanged()
        }
    }

    private val ticker = object : Runnable {
        override fun run() {
            onTimeChanged()
            val now = SystemClock.uptimeMillis()
            handler.postAtTime(this, now + (1000 - now % 1000))
        }
    }

    @Suppress("DEPRECATION")
    private val formatChangeObserver = object : ContentObserver(Handler()) {
        override fun onChange(selfChange: Boolean) {
            chooseFormat()
            onTimeChanged()
        }

        override fun onChange(selfChange: Boolean, uri: Uri?) {
            chooseFormat()
            onTimeChanged()
        }
    }

    init {
        createTime(timeZoneId)
        chooseFormat(false)
    }

    private fun createTime(timeZone: String?) {
        time = if (timeZone != null) Calendar.getInstance(TimeZone.getTimeZone(timeZone)) else Calendar.getInstance()
    }

    fun getFormat12Hour(): CharSequence? = format12

    fun setFormat12Hour(format: CharSequence?) {
        format12 = format
        chooseFormat()
        onTimeChanged()
    }

    fun getFormat24Hour(): CharSequence? = format24

    fun setFormat24Hour(format: CharSequence?) {
        format24 = format
        chooseFormat()
        onTimeChanged()
    }

    fun is24HourModeEnabled(): Boolean = DateFormat.is24HourFormat(context)

    fun getTimeZone(): String? = timeZoneId

    fun setTimeZone(timeZone: String?) {
        timeZoneId = timeZone
        createTime(timeZone)
        onTimeChanged()
    }

    fun getFormat(): CharSequence? = format

    private fun chooseFormat(handleTicker: Boolean = true) {
        format = if (is24HourModeEnabled()) format24 else format12
        val hadSeconds = hasSeconds
        hasSeconds = DateUtils.hasSeconds(format)
        if (handleTicker && attached && hadSeconds != hasSeconds) {
            if (hadSeconds) handler.removeCallbacks(ticker) else ticker.run()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!attached) {
            attached = true
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_TIME_TICK)
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
            }
            context.registerReceiver(intentReceiver, filter, null, handler)
            context.contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, formatChangeObserver)
            createTime(timeZoneId)
            if (hasSeconds) ticker.run() else onTimeChanged()
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        if (attached) {
            context.unregisterReceiver(intentReceiver)
            context.contentResolver.unregisterContentObserver(formatChangeObserver)
            handler.removeCallbacks(ticker)
            attached = false
        }
    }

    private fun onTimeChanged() {
        time.timeInMillis = System.currentTimeMillis()
        text = DateFormat.format(format, time)
    }

    companion object {
        @JvmField
        val DEFAULT_FORMAT_12_HOUR: CharSequence = "hh:mm a"

        @JvmField
        val DEFAULT_FORMAT_24_HOUR: CharSequence = "HH:mm"
    }
}
