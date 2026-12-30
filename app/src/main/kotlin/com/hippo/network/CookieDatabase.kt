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
package com.hippo.network

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import okhttp3.Cookie as OkHttpCookie

@Entity(tableName = "OK_HTTP_3_COOKIE")
internal class Cookie(
    @ColumnInfo(name = "NAME")
    val name: String,
    @ColumnInfo(name = "VALUE")
    val value: String,
    @ColumnInfo(name = "EXPIRES_AT")
    val expiresAt: Long,
    @ColumnInfo(name = "DOMAIN")
    val domain: String,
    @ColumnInfo(name = "PATH")
    val path: String,
    @ColumnInfo(name = "SECURE")
    val secure: Boolean,
    @ColumnInfo(name = "HTTP_ONLY")
    val httpOnly: Boolean,
    @ColumnInfo(name = "PERSISTENT")
    val persistent: Boolean,
    @ColumnInfo(name = "HOST_ONLY")
    val hostOnly: Boolean,
    @PrimaryKey
    @ColumnInfo(name = "_id")
    val id: Long?,
)

@Dao
internal interface CookiesDao {
    @Query("SELECT * FROM OK_HTTP_3_COOKIE ORDER BY _id")
    suspend fun list(): List<Cookie>

    @Query("DELETE FROM OK_HTTP_3_COOKIE WHERE NAME = :name AND DOMAIN = :domain AND PATH = :path")
    suspend fun delete(name: String, domain: String, path: String)

    @Query("DELETE FROM OK_HTTP_3_COOKIE")
    suspend fun clear()

    @Insert
    suspend fun insert(cookies: List<Cookie>)

    @Transaction
    suspend fun applyChanges(reset: Boolean, removed: List<CookieKey>, added: List<Cookie>) {
        if (reset) clear() else removed.forEach { delete(it.name, it.domain, it.path) }
        if (added.isNotEmpty()) insert(added)
    }
}

@Database(entities = [Cookie::class], version = 2, autoMigrations = [AutoMigration(from = 1, to = 2)])
internal abstract class CookiesDatabase : RoomDatabase() {
    abstract fun cookiesDao(): CookiesDao

    companion object {
        fun open(context: Context): CookiesDao = Room.databaseBuilder(context, CookiesDatabase::class.java, "okhttp3-cookie.db")
            .build().cookiesDao()
    }
}

internal fun Cookie.toOkHttp3Cookie(): OkHttpCookie = OkHttpCookie.Builder().apply {
    name(name)
    value(value)
    expiresAt(expiresAt)
    if (hostOnly) hostOnlyDomain(domain) else domain(domain)
    path(path)
    if (secure) secure()
    if (httpOnly) httpOnly()
}.build()

internal fun OkHttpCookie.toCookie(): Cookie = Cookie(
    name = name,
    value = value,
    expiresAt = expiresAt,
    domain = domain,
    path = path,
    secure = secure,
    httpOnly = httpOnly,
    persistent = persistent,
    hostOnly = hostOnly,
    id = null,
)
