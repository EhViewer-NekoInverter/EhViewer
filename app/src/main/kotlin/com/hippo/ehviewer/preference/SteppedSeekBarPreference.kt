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
package com.hippo.ehviewer.preference

import android.content.Context
import android.content.res.TypedArray
import android.util.AttributeSet
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.content.withStyledAttributes
import androidx.preference.Preference
import androidx.preference.PreferenceViewHolder
import com.hippo.ehviewer.R
import kotlin.math.abs

/**
 * A seek bar that only offers the integers listed in `app:steps`, and shows the selected one through `app:valueFormat`
 * (a format string with one `%d`), so that the value can carry a unit. The selected value itself is stored.
 */
class SteppedSeekBarPreference @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : Preference(context, attrs) {
    private var steps = IntArray(0)
    private var valueFormat = "%d"
    private var value = 0

    init {
        layoutResource = R.layout.preference_stepped_seekbar
        // The row isn't clickable, only its seek bar is
        isSelectable = false
        context.withStyledAttributes(attrs, R.styleable.SteppedSeekBarPreference) {
            getResourceId(R.styleable.SteppedSeekBarPreference_steps, 0).takeIf { it != 0 }?.let {
                steps = context.resources.getIntArray(it)
            }
            getString(R.styleable.SteppedSeekBarPreference_valueFormat)?.let { valueFormat = it }
        }
        require(steps.isNotEmpty()) { "SteppedSeekBarPreference needs app:steps" }
    }

    private fun indexOfNearest(value: Int): Int = steps.indices.minBy { abs(steps[it] - value) }

    private fun format(index: Int) = valueFormat.format(steps[index])

    private fun commit(index: Int) {
        val newValue = steps[index]
        if (newValue == value) return
        if (!callChangeListener(newValue)) {
            notifyChanged()
            return
        }
        value = newValue
        persistInt(newValue)
    }

    // Called by the Preference constructor, before this class's own fields are initialised, so it can't use them
    override fun onGetDefaultValue(a: TypedArray, index: Int): Any = a.getInt(index, 0)

    override fun onSetInitialValue(defaultValue: Any?) {
        value = steps[indexOfNearest(getPersistedInt((defaultValue as? Int) ?: steps.first()))]
    }

    override fun onBindViewHolder(holder: PreferenceViewHolder) {
        val titleView = holder.findViewById(android.R.id.title) as? TextView
        val titleColors = titleView?.textColors
        super.onBindViewHolder(holder)
        // A preference that isn't selectable gets its title painted in the summary colour by the base class
        titleColors?.let { titleView.setTextColor(it) }
        holder.itemView.isClickable = false
        val seekBar = holder.findViewById(R.id.stepped_seekbar) as SeekBar
        val valueText = holder.findViewById(R.id.stepped_seekbar_value) as TextView
        seekBar.setOnSeekBarChangeListener(null)
        seekBar.max = steps.lastIndex
        seekBar.progress = indexOfNearest(value)
        seekBar.isEnabled = isEnabled
        valueText.text = format(seekBar.progress)
        seekBar.setOnSeekBarChangeListener(
            object : SeekBar.OnSeekBarChangeListener {
                private var tracking = false

                override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    valueText.text = format(progress)
                    // Moved by the keyboard or a d-pad, there is no touch to wait for
                    if (!tracking) commit(progress)
                }

                override fun onStartTrackingTouch(seekBar: SeekBar) {
                    tracking = true
                }

                override fun onStopTrackingTouch(seekBar: SeekBar) {
                    tracking = false
                    commit(seekBar.progress)
                }
            },
        )
    }
}
