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
package com.hippo.easyrecyclerview

import android.content.Context
import android.graphics.PointF
import android.util.Log
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.StaggeredGridLayoutManager
import com.hippo.yorozuya.MathUtils
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import kotlin.math.abs
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

object LayoutManagerUtils {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val TAG = LayoutManagerUtils::class.java.simpleName
    private val scrollDirectionMethod: Method? = try {
        StaggeredGridLayoutManager::class.java.getDeclaredMethod(
            "calculateScrollDirectionForPosition",
            Int::class.javaPrimitiveType,
        ).apply {
            isAccessible = true
        }
    } catch (e: NoSuchMethodException) {
        Log.e(TAG, "Error", e)
        null
    } catch (e: SecurityException) {
        Log.e(TAG, "Error", e)
        null
    }

    fun scrollToPositionWithOffset(
        layoutManager: RecyclerView.LayoutManager,
        position: Int,
        offset: Int,
    ) {
        when (layoutManager) {
            is LinearLayoutManager -> {
                layoutManager.scrollToPositionWithOffset(position, offset)
            }
            is StaggeredGridLayoutManager -> {
                layoutManager.scrollToPositionWithOffset(position, offset)
            }
            else -> {
                throw IllegalStateException(
                    "Can't do scrollToPositionWithOffset for " +
                        layoutManager.javaClass.name,
                )
            }
        }
    }

    fun smoothScrollToPosition(
        layoutManager: RecyclerView.LayoutManager,
        context: Context,
        position: Int,
        millisecondsPerInch: Int = -1,
    ) {
        val smoothScroller = when (layoutManager) {
            is LinearLayoutManager -> {
                object : SimpleSmoothScroller(context, millisecondsPerInch.toFloat()) {
                    override fun computeScrollVectorForPosition(targetPosition: Int): PointF? = layoutManager.computeScrollVectorForPosition(targetPosition)
                }
            }
            is StaggeredGridLayoutManager -> {
                object : SimpleSmoothScroller(context, millisecondsPerInch.toFloat()) {
                    override fun computeScrollVectorForPosition(targetPosition: Int): PointF? {
                        val method = requireNotNull(scrollDirectionMethod)
                        val direction = try {
                            method.invoke(layoutManager, targetPosition) as Int
                        } catch (e: IllegalAccessException) {
                            Log.e(TAG, "Error", e)
                            0
                        } catch (e: InvocationTargetException) {
                            Log.e(TAG, "Error", e)
                            0
                        }
                        return when {
                            direction == 0 -> null
                            layoutManager.orientation == StaggeredGridLayoutManager.HORIZONTAL ->
                                PointF(direction.toFloat(), 0f)
                            else -> PointF(0f, direction.toFloat())
                        }
                    }
                }
            }
            else -> {
                throw IllegalStateException(
                    "Can't do smoothScrollToPosition for " +
                        layoutManager.javaClass.name,
                )
            }
        }
        smoothScroller.targetPosition = position
        layoutManager.startSmoothScroll(smoothScroller)
    }

    fun scrollToPositionProperly(
        layoutManager: RecyclerView.LayoutManager,
        context: Context,
        position: Int,
        listener: OnScrollToPositionListener?,
    ) {
        scope.launch {
            delay(200.milliseconds)
            val first = getFirstVisibleItemPosition(layoutManager)
            val last = getLastVisibleItemPosition(layoutManager)
            val offset = abs(position - first)
            val max = last - first
            if (offset < max && max > 0) {
                smoothScrollToPosition(
                    layoutManager,
                    context,
                    position,
                    MathUtils.lerp(100, 25, (offset / max).toFloat()),
                )
            } else {
                scrollToPositionWithOffset(layoutManager, position, 0)
                listener?.onScrollToPosition(position)
            }
        }
    }

    fun getFirstVisibleItemPosition(layoutManager: RecyclerView.LayoutManager): Int = when (layoutManager) {
        is LinearLayoutManager -> {
            layoutManager.findFirstVisibleItemPosition()
        }
        is StaggeredGridLayoutManager -> {
            val positions =
                layoutManager.findFirstVisibleItemPositions(null)
            positions.minOrNull() ?: RecyclerView.NO_POSITION
        }
        else -> {
            throw IllegalStateException(
                "Can't do getFirstVisibleItemPosition for " +
                    layoutManager.javaClass.name,
            )
        }
    }

    fun getLastVisibleItemPosition(layoutManager: RecyclerView.LayoutManager): Int = when (layoutManager) {
        is LinearLayoutManager -> {
            layoutManager.findLastVisibleItemPosition()
        }
        is StaggeredGridLayoutManager -> {
            val positions =
                layoutManager.findLastVisibleItemPositions(null)
            positions.maxOrNull() ?: RecyclerView.NO_POSITION
        }
        else -> {
            throw IllegalStateException(
                "Can't do getLastVisibleItemPosition for " +
                    layoutManager.javaClass.name,
            )
        }
    }

    fun interface OnScrollToPositionListener {
        fun onScrollToPosition(position: Int)
    }
}
