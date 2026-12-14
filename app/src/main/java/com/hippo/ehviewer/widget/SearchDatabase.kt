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

import android.content.ContentValues
import android.content.Context
import android.database.SQLException
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.util.Log
import com.hippo.util.SqlUtils

class SearchDatabase private constructor(context: Context) {
    private val database = DatabaseHelper(context).writableDatabase

    fun getSuggestions(prefix: String?, limit: Int): Array<String?> {
        val sql = buildString {
            append("SELECT * FROM ").append(TABLE_SUGGESTIONS)
            if (!prefix.isNullOrEmpty()) {
                append(" WHERE ").append(COLUMN_QUERY).append(" LIKE '")
                    .append(SqlUtils.sqlEscapeString(prefix)).append("%'")
            }
            append(" ORDER BY ").append(COLUMN_DATE).append(" DESC LIMIT ").append(limit.coerceAtLeast(0))
        }
        return try {
            val queries = mutableListOf<String?>()
            database.rawQuery(sql, null).use { cursor ->
                val queryIndex = cursor.getColumnIndex(COLUMN_QUERY)
                if (cursor.moveToFirst()) {
                    while (!cursor.isAfterLast) {
                        val suggestion = cursor.getString(queryIndex)
                        if (!prefix!!.equals(suggestion)) queries.add(suggestion)
                        cursor.moveToNext()
                    }
                }
            }
            queries.toTypedArray()
        } catch (e: SQLException) {
            Log.e(TAG, "Unable to load search suggestions", e)
            emptyArray()
        }
    }

    fun addQuery(query: String?) {
        if (query.isNullOrEmpty()) return
        deleteQuery(query)
        val values = ContentValues().apply {
            put(COLUMN_QUERY, query)
            put(COLUMN_DATE, System.currentTimeMillis())
        }
        database.insert(TABLE_SUGGESTIONS, null, values)
        truncateHistory(MAX_HISTORY)
    }

    fun deleteQuery(query: String?) {
        database.delete(TABLE_SUGGESTIONS, "$COLUMN_QUERY=?", arrayOf(query))
    }

    fun clearQuery() = truncateHistory(0)

    private fun truncateHistory(maxEntries: Int) {
        require(maxEntries >= 0)
        try {
            val selection = if (maxEntries > 0) {
                "_id IN (SELECT _id FROM $TABLE_SUGGESTIONS ORDER BY $COLUMN_DATE DESC LIMIT -1 OFFSET $maxEntries)"
            } else {
                null
            }
            database.delete(TABLE_SUGGESTIONS, selection, null)
        } catch (e: RuntimeException) {
            Log.e(TAG, "truncateHistory", e)
        }
    }

    private class DatabaseHelper(context: Context) : SQLiteOpenHelper(context, DATABASE_NAME, null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE $TABLE_SUGGESTIONS (_id INTEGER PRIMARY KEY, `$COLUMN_QUERY` TEXT,$COLUMN_DATE LONG);")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            db.execSQL("DROP TABLE IF EXISTS $TABLE_SUGGESTIONS")
            onCreate(db)
        }
    }

    companion object {
        const val COLUMN_QUERY = "query"
        const val COLUMN_DATE = "date"
        private const val TAG = "SearchDatabase"
        private const val DATABASE_NAME = "search_database.db"
        private const val TABLE_SUGGESTIONS = "suggestions"
        private const val MAX_HISTORY = 100
        private var instance: SearchDatabase? = null

        @JvmStatic
        fun getInstance(context: Context): SearchDatabase = instance ?: SearchDatabase(context.applicationContext)
            .also { instance = it }
    }
}
