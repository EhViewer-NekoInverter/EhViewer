/*
 * Copyright 2015 Hippo Seven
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

object LayoutUtils {
    @JvmStatic
    fun dp2pix(context: Context, dp: Float): Int = (dp * context.resources.displayMetrics.density + 0.5f).toInt()

    @JvmStatic
    fun pix2dp(context: Context, pix: Int): Float = pix / context.resources.displayMetrics.density

    @Suppress("DEPRECATION")
    @JvmStatic
    fun sp2pix(context: Context, sp: Float): Int = (sp * context.resources.displayMetrics.scaledDensity + 0.5f).toInt()

    @Suppress("DEPRECATION")
    @JvmStatic
    fun pix2sp(context: Context, pix: Float): Float = pix / context.resources.displayMetrics.scaledDensity
}
