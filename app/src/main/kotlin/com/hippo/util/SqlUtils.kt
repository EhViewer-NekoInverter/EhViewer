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

package com.hippo.util

import android.database.Cursor
import android.database.SQLException
import android.database.sqlite.SQLiteDatabase
import android.util.Log

object SqlUtils {
    fun exeSQLSafely(db: SQLiteDatabase, sql: String) {
        try {
            db.execSQL(sql)
        } catch (e: SQLException) {
            Log.e("SqlUtils", "Unable to execute SQL", e)
        }
    }

    fun dropTable(db: SQLiteDatabase, tableName: String) {
        exeSQLSafely(db, "DROP TABLE IF EXISTS $tableName")
    }

    fun dropAllTable(db: SQLiteDatabase) {
        val tables = db.rawQuery("SELECT * FROM sqlite_master WHERE type='table';", null).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    cursor.getString(1)
                        .takeUnless { it == "android_metadata" || it == "sqlite_sequence" }
                        ?.let(::add)
                }
            }
        }
        tables.forEach { dropTable(db, it) }
    }

    fun sqlEscapeString(value: String): String = value.replace("'", "''")

    private inline fun <T> readColumn(cursor: Cursor, column: String, default: T, read: (Int) -> T): T = try {
        val index = cursor.getColumnIndex(column)
        if (index != -1) read(index) else default
    } catch (e: RuntimeException) {
        Log.e("SqlUtils", "Unable to read column $column", e)
        default
    }

    fun getBoolean(cursor: Cursor, column: String, defValue: Boolean): Boolean = readColumn(cursor, column, defValue) { cursor.getInt(it) != 0 }

    fun getInt(cursor: Cursor, column: String, defValue: Int): Int = readColumn(cursor, column, defValue, cursor::getInt)

    fun getLong(cursor: Cursor, column: String, defValue: Long): Long = readColumn(cursor, column, defValue, cursor::getLong)

    fun getFloat(cursor: Cursor, column: String, defValue: Float): Float = readColumn(cursor, column, defValue, cursor::getFloat)

    fun getString(cursor: Cursor, column: String, defValue: String?): String? = readColumn(cursor, column, defValue, cursor::getString)
}
