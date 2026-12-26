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
package com.hippo.glgallery

/** Reading direction; [ordinal] is the persisted value. */
enum class LayoutMode { LEFT_TO_RIGHT, RIGHT_TO_LEFT, TOP_TO_BOTTOM }

/** How a page is scaled to the screen; [ordinal] is the persisted value. */
enum class ScaleMode { ORIGIN, FIT_WIDTH, FIT_HEIGHT, FIT, FIXED }

/** Where a zoomed page starts; [ordinal] is the persisted value. */
enum class StartPosition { TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT, CENTER }

internal inline fun <reified E : Enum<E>> enumOf(ordinal: Int, default: E): E = enumValues<E>().getOrElse(ordinal) { default }
