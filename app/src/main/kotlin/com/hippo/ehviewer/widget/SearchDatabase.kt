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

package com.hippo.ehviewer.widget

import android.content.Context
import android.database.SQLException
import android.util.Log
import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RenameColumn
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.AutoMigrationSpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@Entity(tableName = "suggestions")
internal data class SearchHistoryEntry(
    @ColumnInfo(name = "query") val query: String?,
    @ColumnInfo(name = "searched_at") val date: Long?,
    @PrimaryKey(autoGenerate = true) @ColumnInfo(name = "_id") val id: Long = 0,
)

internal data class HistoryQuery(val query: String?)

@Dao
internal abstract class SearchHistoryDao {
    @Query("SELECT `query` FROM suggestions WHERE :prefix = '' OR `query` LIKE :prefix || '%' ORDER BY searched_at DESC LIMIT :limit")
    abstract suspend fun find(prefix: String, limit: Int): List<HistoryQuery>

    @Insert
    protected abstract suspend fun insert(entry: SearchHistoryEntry)

    @Query("DELETE FROM suggestions WHERE `query` = :query")
    abstract suspend fun delete(query: String)

    @Query("DELETE FROM suggestions WHERE _id IN (SELECT _id FROM suggestions ORDER BY searched_at DESC LIMIT -1 OFFSET 100)")
    protected abstract suspend fun trim()

    @Query("DELETE FROM suggestions")
    abstract suspend fun clear()

    @Transaction
    open suspend fun record(query: String) {
        delete(query)
        insert(SearchHistoryEntry(query, System.currentTimeMillis()))
        trim()
    }
}

@Database(
    entities = [SearchHistoryEntry::class],
    version = 2,
    autoMigrations = [AutoMigration(from = 1, to = 2, spec = SearchDatabase.LegacyHistory::class)],
)
abstract class SearchDatabase : RoomDatabase() {
    internal abstract fun history(): SearchHistoryDao

    private val writes = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val historyLock = Mutex()

    suspend fun getSuggestions(prefix: String, limit: Int): List<String> = historyLock.withLock {
        try {
            history().find(prefix, limit.coerceAtLeast(0)).mapNotNull { it.query?.takeUnless { query -> query == prefix } }
        } catch (e: SQLException) {
            Log.e("SearchDatabase", "Unable to load search suggestions", e)
            emptyList()
        }
    }

    fun recordInBackground(query: String) = enqueueWrite {
        if (query.isNotEmpty()) record(query)
    }

    fun deleteInBackground(query: String) = enqueueWrite { delete(query) }

    private fun enqueueWrite(write: suspend SearchHistoryDao.() -> Unit) = writes.launch {
        historyLock.withLock {
            try {
                history().write()
            } catch (e: SQLException) {
                Log.e("SearchDatabase", "Unable to update search history", e)
            }
        }
    }

    suspend fun clearQuery() = historyLock.withLock { history().clear() }

    // Renaming the legacy LONG column makes Room rebuild the table with its expected affinities.
    @RenameColumn(tableName = "suggestions", fromColumnName = "date", toColumnName = "searched_at")
    class LegacyHistory : AutoMigrationSpec

    companion object {
        fun open(context: Context): SearchDatabase = Room.databaseBuilder(context, SearchDatabase::class.java, "search_database.db").build()
    }
}
