/*
 * Copyright 2017 Hippo Seven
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
package com.hippo.database

import android.content.Context
import android.database.sqlite.SQLiteOpenHelper

class MSQLiteBuilder {
    companion object {
        const val COLUMN_ID = "_id"
        private val javaTypeToSqliteType = mapOf(
            Boolean::class.javaPrimitiveType to "INTEGER NOT NULL DEFAULT 0",
            Byte::class.javaPrimitiveType to "INTEGER NOT NULL DEFAULT 0",
            Short::class.javaPrimitiveType to "INTEGER NOT NULL DEFAULT 0",
            Int::class.javaPrimitiveType to "INTEGER NOT NULL DEFAULT 0",
            Long::class.javaPrimitiveType to "INTEGER NOT NULL DEFAULT 0",
            Float::class.javaPrimitiveType to "REAL NOT NULL DEFAULT 0",
            Double::class.javaPrimitiveType to "REAL NOT NULL DEFAULT 0",
            String::class.java to "TEXT",
        )

        private fun getSqliteType(clazz: Class<*>): String = javaTypeToSqliteType[clazz] ?: throw IllegalStateException("Unknown type: $clazz")
    }

    private val statementsByVersion = mutableMapOf<Int, List<String>>()
    private var version = 0
    private var statements: MutableList<String>? = null

    /**
     * Bump database version.
     */
    fun version(version: Int): MSQLiteBuilder {
        check(version > this.version) {
            "New version must be bigger than current version. " +
                "current version: ${this.version}, new version: $version."
        }
        this.version = version
        statements = mutableListOf<String>().also {
            statementsByVersion[version] = it
        }
        return this
    }

    /**
     * Creates a table with an integer [COLUMN_ID] primary key.
     */
    fun createTable(
        table: String,
        column: String = COLUMN_ID,
        clazz: Class<*> = Integer.TYPE,
    ): MSQLiteBuilder = statement(
        "CREATE TABLE $table ($column ${getSqliteType(clazz)} PRIMARY KEY);",
    )

    /**
     * Drops a table.
     */
    fun dropTable(table: String): MSQLiteBuilder = statement("DROP TABLE $table;")

    /**
     * Inserts a column to the table.
     */
    fun insertColumn(table: String, column: String, clazz: Class<*>): MSQLiteBuilder = statement(
        "ALTER TABLE $table ADD COLUMN $column ${getSqliteType(clazz)};",
    )

    /**
     * Add a statement.
     */
    fun statement(statement: String): MSQLiteBuilder {
        checkNotNull(statements) { "Call version() first!" }.add(statement)
        return this
    }

    /**
     * Build a SQLiteOpenHelper from it.
     */
    fun build(context: Context, name: String?, version: Int): SQLiteOpenHelper = MSQLiteOpenHelper(context, name, version, this)

    fun getStatements(oldVersion: Int, newVersion: Int): List<String> = (oldVersion + 1..newVersion).flatMap { statementsByVersion[it].orEmpty() }
}
