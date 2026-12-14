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

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.os.BatteryManager
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.content.withStyledAttributes
import com.hippo.drawable.BatteryDrawable
import com.hippo.ehviewer.R

class BatteryView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : AppCompatTextView(
    context,
    attrs,
    defStyleAttr,
) {
    private var color = 0
    private var warningColor = 0
    private var currentColor = 0
    private var level = 0
    private var charging = false
    private lateinit var drawable: BatteryDrawable
    private var attached = false
    private var isChargerWorking = false
    private val charger: Runnable = object : Runnable {
        private var level = 0
        override fun run() {
            level += 2
            if (level > 100) {
                level = 0
            }
            drawable.setElect(level, false)
            getHandler().postDelayed(this, 200)
        }
    }
    private val intentReceiver: BroadcastReceiver = object : BroadcastReceiver() {
        @SuppressLint("SetTextI18n")
        override fun onReceive(context: Context, intent: Intent) {
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / intent.getIntExtra(BatteryManager.EXTRA_SCALE, 0)
            val charging = (
                intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                    == BatteryManager.BATTERY_STATUS_CHARGING
                )
            if (level != this@BatteryView.level || charging != this@BatteryView.charging) {
                this@BatteryView.level = level
                this@BatteryView.charging = charging
                if (charging && level != 100) {
                    startCharger()
                } else {
                    stopCharger()
                    drawable.setElect(level)
                }
                if (level <= BatteryDrawable.WARN_LIMIT && !charging) {
                    setTextColor(warningColor)
                } else {
                    setTextColor(color)
                }
                text = "$level%"
            }
        }
    }

    init {
        init()
        context.withStyledAttributes(
            attrs,
            R.styleable.BatteryView,
            defStyleAttr,
            0,
        ) {
            color = getColor(R.styleable.BatteryView_color, Color.WHITE)
            warningColor = getColor(R.styleable.BatteryView_warningColor, Color.RED)
        }
        drawable.setColor(color)
        drawable.setWarningColor(warningColor)
    }

    private fun init() {
        drawable = BatteryDrawable()
        val height = textSize.toInt()
        drawable.setBounds(0, 0, (height / 0.618f).toInt(), height)
        setCompoundDrawables(drawable, null, null, null)
    }

    override fun setTextColor(color: Int) {
        if (currentColor == color) {
            return
        }
        currentColor = color
        super.setTextColor(color)
    }

    private fun startCharger() {
        if (!isChargerWorking) {
            getHandler().post(charger)
            isChargerWorking = true
        }
    }

    private fun stopCharger() {
        if (isChargerWorking) {
            getHandler().removeCallbacks(charger)
            isChargerWorking = false
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!attached) {
            attached = true
            registerReceiver()
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        if (attached) {
            unregisterReceiver()
            stopCharger()
            attached = false
        }
    }

    private fun registerReceiver() {
        val filter = IntentFilter()
        filter.addAction(Intent.ACTION_BATTERY_CHANGED)
        context.registerReceiver(intentReceiver, filter, null, getHandler())
    }

    private fun unregisterReceiver() {
        context.unregisterReceiver(intentReceiver)
    }
}
