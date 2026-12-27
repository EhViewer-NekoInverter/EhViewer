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
package com.hippo.network

import com.hippo.ehviewer.EhApplication
import com.hippo.ehviewer.R

class StatusCodeException(val responseCode: Int) : Exception() {
    override val message: String = errorMessages()[responseCode] ?: DEFAULT_ERROR_MESSAGE

    val isIdentifiedResponseCode: Boolean
        get() = DEFAULT_ERROR_MESSAGE != message

    override fun getLocalizedMessage(): String = message

    companion object {
        private const val DEFAULT_ERROR_MESSAGE = "Error response code"

        // Built on demand, as the language can change while the process lives
        private fun errorMessages() = with(EhApplication.application.resources) {
            mapOf(
                400 to getString(R.string.error_status_code_400),
                401 to getString(R.string.error_status_code_401),
                402 to getString(R.string.error_status_code_402),
                403 to getString(R.string.error_status_code_403),
                404 to getString(R.string.error_status_code_404),
                405 to getString(R.string.error_status_code_405),
                406 to getString(R.string.error_status_code_406),
                407 to getString(R.string.error_status_code_407),
                408 to getString(R.string.error_status_code_408),
                409 to getString(R.string.error_status_code_409),
                410 to getString(R.string.error_status_code_410),
                411 to getString(R.string.error_status_code_411),
                412 to getString(R.string.error_status_code_412),
                413 to getString(R.string.error_status_code_413),
                414 to getString(R.string.error_status_code_414),
                415 to getString(R.string.error_status_code_415),
                416 to getString(R.string.error_status_code_416),
                417 to getString(R.string.error_status_code_417),
                500 to getString(R.string.error_status_code_500),
                501 to getString(R.string.error_status_code_501),
                502 to getString(R.string.error_status_code_502),
                503 to getString(R.string.error_status_code_503),
                504 to getString(R.string.error_status_code_504),
                505 to getString(R.string.error_status_code_505),
            )
        }
    }
}
