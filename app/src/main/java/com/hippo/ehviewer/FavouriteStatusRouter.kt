/*
 * Copyright 2019 Hippo Seven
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

package com.hippo.ehviewer

import android.annotation.SuppressLint
import com.hippo.ehviewer.client.data.GalleryInfo
import com.hippo.yorozuya.IntIdGenerator

open class FavouriteStatusRouter {
    private val idGenerator = IntIdGenerator(Settings.getInt(KEY_DATA_MAP_NEXT_ID, 0))

    @SuppressLint("UseSparseArrays")
    private val maps = HashMap<Int, MutableMap<Long, GalleryInfo>>()
    private val listeners = ArrayList<Listener>()

    open fun saveDataMap(map: MutableMap<Long, GalleryInfo>): Int {
        val id = idGenerator.nextId()
        maps[id] = map
        Settings.putInt(KEY_DATA_MAP_NEXT_ID, idGenerator.nextId())
        return id
    }

    open fun restoreDataMap(id: Int): MutableMap<Long, GalleryInfo>? = maps.remove(id)

    open fun modifyFavourites(gid: Long, slot: Int) {
        for (map in maps.values) map[gid]?.favoriteSlot = slot
        for (listener in listeners) listener.onModifyFavourites(gid, slot)
    }

    open fun addListener(listener: Listener) {
        listeners.add(listener)
    }

    open fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    fun interface Listener {
        fun onModifyFavourites(gid: Long, slot: Int)
    }

    companion object {
        private const val KEY_DATA_MAP_NEXT_ID = "data_map_next_id"
    }
}
