/*
 * Copyright (C) 2015 Hippo Seven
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

package com.hippo.yorozuya

import android.content.Context
import android.content.res.Resources
import android.util.TypedValue
import androidx.annotation.AttrRes

object ResourcesUtils {
    private val accessLock = Any()
    private val tempValue = TypedValue()

    @JvmStatic
    fun getFloat(resources: Resources, resId: Int): Float {
        val value = TypedValue()
        resources.getValue(resId, value, true)
        return value.float
    }

    @JvmStatic
    fun getAttrColor(context: Context, @AttrRes attrId: Int): Int = synchronized(accessLock) {
        context.theme.resolveAttribute(attrId, tempValue, true)
        if (tempValue.type in TypedValue.TYPE_FIRST_INT..TypedValue.TYPE_LAST_INT) {
            tempValue.data
        } else {
            throw invalidAttribute(attrId, tempValue.type)
        }
    }

    @JvmStatic
    fun getAttrBoolean(context: Context, @AttrRes attrId: Int): Boolean = synchronized(accessLock) {
        context.theme.resolveAttribute(attrId, tempValue, true)
        if (tempValue.type in TypedValue.TYPE_FIRST_INT..TypedValue.TYPE_LAST_INT) {
            tempValue.data != 0
        } else {
            throw invalidAttribute(attrId, tempValue.type)
        }
    }

    @JvmStatic
    fun getAttrDimensionPixelOffset(context: Context, @AttrRes attrId: Int): Int = synchronized(accessLock) {
        context.theme.resolveAttribute(attrId, tempValue, true)
        if (tempValue.type == TypedValue.TYPE_DIMENSION) {
            TypedValue.complexToDimensionPixelOffset(tempValue.data, context.resources.displayMetrics)
        } else {
            throw invalidAttribute(attrId, tempValue.type)
        }
    }

    private fun invalidAttribute(attrId: Int, type: Int) = Resources.NotFoundException(
        "Attribute ID #0x${Integer.toHexString(attrId)} type #0x${Integer.toHexString(type)} is not valid",
    )
}
