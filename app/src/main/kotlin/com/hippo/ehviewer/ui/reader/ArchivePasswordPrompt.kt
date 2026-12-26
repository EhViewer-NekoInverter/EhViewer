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
package com.hippo.ehviewer.ui.reader

import android.app.Activity
import androidx.appcompat.app.AlertDialog
import com.hippo.app.EditTextDialogBuilder
import com.hippo.ehviewer.R
import com.hippo.util.withUIContext
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.suspendCancellableCoroutine

/** Asks the user for the password of an archive, whenever the archive requests one. */
class ArchivePasswordPrompt(private val activity: Activity) {
    private val builder = EditTextDialogBuilder(activity, null, activity.getString(R.string.archive_passwd)).apply {
        setTitle(activity.getString(R.string.archive_need_passwd))
        setPositiveButton(activity.getString(android.R.string.ok), null)
    }
    private val dialog: AlertDialog = builder.create().apply { setCanceledOnTouchOutside(false) }
    private val pending = AtomicReference<Continuation<String>?>(null)
    private var shown = false

    /** Emits a password every time the user submits one; each wrong password is reported back in the dialog. */
    val passwords: Flow<String> = flow {
        if (!shown) {
            withUIContext {
                shown = true
                show()
            }
        }
        while (true) {
            currentCoroutineContext().ensureActive()
            val password = suspendCancellableCoroutine { continuation ->
                pending.set(continuation)
                continuation.invokeOnCancellation { dialog.dismiss() }
            }
            emit(password)
            withUIContext { builder.setError(activity.getString(R.string.passwd_wrong)) }
        }
    }

    fun dismiss() = dialog.dismiss()

    private fun show() {
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val password = builder.text
            if (password.isEmpty()) {
                builder.setError(activity.getString(R.string.passwd_cannot_be_empty))
            } else {
                pending.getAndSet(null)?.resume(password)
            }
        }
        dialog.setOnCancelListener { activity.finish() }
    }
}
