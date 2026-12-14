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

open class AssertError(message: String?) : Error(message)

open class AssertException(message: String?) : Exception(message)

object AssertUtils {
    @JvmStatic
    fun assertTrue(cond: Boolean) = assertTrue("Condition has to be true.", cond)

    @JvmStatic
    @Throws(AssertException::class)
    fun assertTrueEx(cond: Boolean) = assertTrueEx("Condition has to be true.", cond)

    @JvmStatic
    fun assertTrue(message: String?, cond: Boolean) {
        if (!cond) throw AssertError(message)
    }

    @JvmStatic
    @Throws(AssertException::class)
    fun assertTrueEx(message: String?, cond: Boolean) {
        if (!cond) throw AssertException(message)
    }

    @JvmStatic
    fun assertNull(obj: Any?) = assertNull("Should be null", obj)

    @JvmStatic
    @Throws(AssertException::class)
    fun assertNullEx(obj: Any?) = assertNullEx("Should be null", obj)

    @JvmStatic
    fun assertNull(message: String?, obj: Any?) {
        if (obj != null) throw AssertError(message)
    }

    @JvmStatic
    @Throws(AssertException::class)
    fun assertNullEx(message: String?, obj: Any?) {
        if (obj != null) throw AssertException(message)
    }

    @JvmStatic
    fun assertNotNull(obj: Any?) = assertNotNull("Should not be null", obj)

    @JvmStatic
    @Throws(AssertException::class)
    fun assertNotNullEx(obj: Any?) = assertNotNullEx("Should not be null", obj)

    @JvmStatic
    fun assertNotNull(message: String?, obj: Any?) {
        if (obj == null) throw AssertError(message)
    }

    @JvmStatic
    @Throws(AssertException::class)
    fun assertNotNullEx(message: String?, obj: Any?) {
        if (obj == null) throw AssertException(message)
    }

    @JvmStatic
    fun assertEquals(expected: Int, actual: Int) = assertEquals("Should be $expected, but it is $actual", expected, actual)

    @JvmStatic
    @Throws(AssertException::class)
    fun assertEqualsEx(expected: Int, actual: Int) = assertEqualsEx("Should be $expected, but it is $actual", expected, actual)

    @JvmStatic
    fun assertEquals(message: String?, expected: Int, actual: Int) {
        if (expected != actual) throw AssertError(message)
    }

    @JvmStatic
    @Throws(AssertException::class)
    fun assertEqualsEx(message: String?, expected: Int, actual: Int) {
        if (expected != actual) throw AssertException(message)
    }

    @JvmStatic
    fun assertInstanceOf(obj: Any?, clazz: Class<*>) = assertInstanceOf("The object should be instance of ${clazz.name}", obj, clazz)

    @JvmStatic
    @Throws(AssertException::class)
    fun assertInstanceOfEx(obj: Any?, clazz: Class<*>) = assertInstanceOfEx("The object should be instance of ${clazz.name}", obj, clazz)

    @JvmStatic
    fun assertInstanceOf(message: String?, obj: Any?, clazz: Class<*>) {
        if (!clazz.isInstance(obj)) throw AssertError(message)
    }

    @JvmStatic
    @Throws(AssertException::class)
    fun assertInstanceOfEx(message: String?, obj: Any?, clazz: Class<*>) {
        if (!clazz.isInstance(obj)) throw AssertException(message)
    }
}
