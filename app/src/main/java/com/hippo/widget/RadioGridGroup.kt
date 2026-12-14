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

package com.hippo.widget

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.RadioButton
import androidx.annotation.IdRes
import com.hippo.yorozuya.ViewUtils

class RadioGridGroup : SimpleGridLayout {
    @get:IdRes
    var checkedRadioButtonId = View.NO_ID
        private set
    private var protectFromCheckedChange = false
    private var onCheckedChangeListener: OnCheckedChangeListener? = null
    private val childOnCheckedChangeListener = CompoundButton.OnCheckedChangeListener { button, _ ->
        if (!protectFromCheckedChange) {
            protectFromCheckedChange = true
            if (checkedRadioButtonId != View.NO_ID) setCheckedStateForView(checkedRadioButtonId, false)
            protectFromCheckedChange = false
            setCheckedId(button.id)
        }
    }
    private val passThroughListener = PassThroughHierarchyChangeListener()

    constructor(context: Context, attrs: AttributeSet?) : super(context, attrs) {
        init(context, attrs)
    }

    constructor(context: Context, attrs: AttributeSet?, defStyle: Int) : super(context, attrs, defStyle) {
        init(context, attrs)
    }

    private fun init(context: Context, attrs: AttributeSet?) {
        val attributes = context.obtainStyledAttributes(attrs, intArrayOf(android.R.attr.checkedButton))
        try {
            val value = attributes.getResourceId(0, View.NO_ID)
            if (value != View.NO_ID) checkedRadioButtonId = value
        } finally {
            attributes.recycle()
        }
        super.setOnHierarchyChangeListener(passThroughListener)
    }

    override fun setOnHierarchyChangeListener(listener: OnHierarchyChangeListener?) {
        passThroughListener.listener = listener
    }

    override fun onFinishInflate() {
        super.onFinishInflate()
        if (checkedRadioButtonId != View.NO_ID) {
            protectFromCheckedChange = true
            setCheckedStateForView(checkedRadioButtonId, true)
            protectFromCheckedChange = false
            setCheckedId(checkedRadioButtonId)
        }
    }

    override fun addView(child: View, index: Int, params: ViewGroup.LayoutParams) {
        if (child is RadioButton && child.isChecked) {
            protectFromCheckedChange = true
            if (checkedRadioButtonId != View.NO_ID) setCheckedStateForView(checkedRadioButtonId, false)
            protectFromCheckedChange = false
            setCheckedId(child.id)
        }
        super.addView(child, index, params)
    }

    fun check(@IdRes id: Int) {
        if (id != View.NO_ID && id == checkedRadioButtonId) return
        if (checkedRadioButtonId != View.NO_ID) setCheckedStateForView(checkedRadioButtonId, false)
        if (id != View.NO_ID) setCheckedStateForView(id, true)
        setCheckedId(id)
    }

    private fun setCheckedId(@IdRes id: Int) {
        checkedRadioButtonId = id
        onCheckedChangeListener?.onCheckedChanged(this, id)
    }

    private fun setCheckedStateForView(viewId: Int, checked: Boolean) {
        val view = findViewById<View>(viewId)
        if (view is RadioButton) view.isChecked = checked
    }

    fun clearCheck() = check(View.NO_ID)

    fun setOnCheckedChangeListener(listener: OnCheckedChangeListener?) {
        onCheckedChangeListener = listener
    }

    fun interface OnCheckedChangeListener {
        fun onCheckedChanged(group: RadioGridGroup, @IdRes checkedId: Int)
    }

    private inner class PassThroughHierarchyChangeListener : OnHierarchyChangeListener {
        var listener: OnHierarchyChangeListener? = null

        override fun onChildViewAdded(parent: View, child: View) {
            if (parent === this@RadioGridGroup && child is RadioButton) {
                if (child.id == View.NO_ID) child.id = ViewUtils.generateViewId()
                child.setOnCheckedChangeListener(childOnCheckedChangeListener)
            }
            listener?.onChildViewAdded(parent, child)
        }

        override fun onChildViewRemoved(parent: View, child: View) {
            if (parent === this@RadioGridGroup && child is RadioButton) {
                child.setOnCheckedChangeListener(null)
            }
            listener?.onChildViewRemoved(parent, child)
        }
    }
}
