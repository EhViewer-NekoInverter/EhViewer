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
package com.hippo.preference

import android.app.Dialog
import android.content.Context
import android.content.DialogInterface
import android.content.SharedPreferences
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.appcompat.app.AlertDialog
import androidx.core.content.withStyledAttributes
import androidx.preference.Preference
import com.hippo.ehviewer.R

/**
 * A base class for [Preference] objects that are
 * dialog-based. These preferences will, when clicked, open a dialog showing the
 * actual preference controls.
 */
abstract class DialogPreference(
    context: Context,
    attrs: AttributeSet? = null,
) : Preference(
    context,
    attrs,
),
    DialogInterface.OnClickListener,
    DialogInterface.OnDismissListener {
    var dialogTitle: CharSequence? = null
    var dialogIcon: Drawable? = null
    var positiveButtonText: CharSequence? = null
    var negativeButtonText: CharSequence? = null
    var dialogLayoutResource: Int = 0

    /**
     * The dialog, if it is showing.
     */
    private var currentDialog: AlertDialog? = null

    /**
     * Which button was clicked.
     */
    private var whichButtonClicked = 0

    init {
        context.withStyledAttributes(attrs, R.styleable.DialogPreference, 0, 0) {
            dialogTitle = getString(R.styleable.DialogPreference_dialogTitle)
            if (dialogTitle == null) {
                // Fallback on the regular title of the preference
                // (the one that is seen in the list)
                dialogTitle = title
            }
            dialogIcon = getDrawable(R.styleable.DialogPreference_dialogIcon)
            positiveButtonText = getString(R.styleable.DialogPreference_positiveButtonText)
            negativeButtonText = getString(R.styleable.DialogPreference_negativeButtonText)
            dialogLayoutResource =
                getResourceId(R.styleable.DialogPreference_dialogLayout, dialogLayoutResource)
        }
    }

    /**
     * Prepares the dialog builder to be shown when the preference is clicked.
     * Use this to set custom properties on the dialog.
     *
     * Do not [AlertDialog.Builder.create] or
     * [AlertDialog.Builder.show].
     */
    protected open fun onPrepareDialogBuilder(builder: AlertDialog.Builder) {}

    override fun onClick() {
        if (currentDialog?.isShowing == true) return
        showDialog(null)
    }

    /**
     * Shows the dialog associated with this Preference. This is normally initiated
     * automatically on clicking on the preference. Call this method if you need to
     * show the dialog on some other event.
     *
     * @param state Optional instance state to restore on the dialog
     */
    protected open fun showDialog(state: Bundle?) {
        val context = context

        whichButtonClicked = DialogInterface.BUTTON_NEGATIVE
        val builder = AlertDialog.Builder(context)
            .setTitle(dialogTitle)
            .setIcon(dialogIcon)
            .setPositiveButton(positiveButtonText, this)
            .setNegativeButton(negativeButtonText, this)

        onCreateDialogView()?.let { view ->
            (view.parent as? ViewGroup)?.removeView(view)
            onBindDialogView(view)
            builder.setView(view)
        }

        onPrepareDialogBuilder(builder)

        // Create the dialog
        val dialog = builder.create()
        currentDialog = dialog
        state?.let { dialog.onRestoreInstanceState(it) }
        if (needInputMethod) {
            requestInputMethod(dialog)
        }
        dialog.setOnDismissListener(this)
        dialog.show()

        onDialogCreated(dialog)
    }

    /**
     * Returns whether the preference needs to display a soft input method when the dialog
     * is displayed. Default is false. Subclasses should override this method if they need
     * the soft input method brought up automatically.
     */
    open val needInputMethod: Boolean = false

    /**
     * Sets the required flags on the dialog window to enable input method window to show up.
     */
    private fun requestInputMethod(dialog: Dialog) {
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
    }

    /**
     * Creates the content view for the dialog (if a custom content view is
     * required). By default, it inflates the dialog layout resource if it is
     * set.
     *
     * @return The content View for the dialog.
     * @see dialogLayoutResource
     */
    protected open fun onCreateDialogView(): View? {
        if (dialogLayoutResource == 0) return null
        return LayoutInflater.from(context).inflate(dialogLayoutResource, null)
    }

    /**
     * Binds views in the content View of the dialog to data.
     *
     * @param view The content View of the dialog, if it is custom.
     */
    protected open fun onBindDialogView(view: View) {}

    protected open fun onDialogCreated(dialog: AlertDialog) {}

    override fun onClick(dialog: DialogInterface, which: Int) {
        whichButtonClicked = which
    }

    override fun onDismiss(dialog: DialogInterface) {
        currentDialog = null
        onDialogClosed(whichButtonClicked == DialogInterface.BUTTON_POSITIVE)
    }

    /**
     * Called when the dialog is dismissed and should be used to save data to
     * the [SharedPreferences].
     *
     * @param positiveResult Whether the positive button was clicked (true), or
     * the negative button was clicked or the dialog was canceled (false).
     */
    protected open fun onDialogClosed(positiveResult: Boolean) {}

    /**
     * Gets the dialog that is shown by this preference.
     *
     * @return The dialog, or null if a dialog is not being shown.
     */
    val dialog: Dialog?
        get() = currentDialog

    override fun onSaveInstanceState(): Parcelable? {
        val superState = super.onSaveInstanceState()
        val dialog = currentDialog
        if (dialog?.isShowing != true) {
            return superState
        }

        val myState = SavedState(superState)
        myState.isDialogShowing = true
        myState.dialogBundle = dialog.onSaveInstanceState()
        return myState
    }

    override fun onRestoreInstanceState(state: Parcelable?) {
        if (state == null || state.javaClass != SavedState::class.java) {
            // Didn't save state for us in onSaveInstanceState
            super.onRestoreInstanceState(state)
            return
        }

        val myState = state as SavedState
        super.onRestoreInstanceState(myState.superState)
        if (myState.isDialogShowing) {
            showDialog(myState.dialogBundle)
        }
    }

    private class SavedState : BaseSavedState {
        var isDialogShowing: Boolean = false
        var dialogBundle: Bundle? = null

        constructor(source: Parcel) : super(source) {
            isDialogShowing = source.readInt() == 1
            dialogBundle = source.readBundle(DialogPreference::class.java.classLoader)
        }

        constructor(superState: Parcelable?) : super(superState)

        override fun writeToParcel(dest: Parcel, flags: Int) {
            super.writeToParcel(dest, flags)
            dest.writeInt(if (isDialogShowing) 1 else 0)
            dest.writeBundle(dialogBundle)
        }

        companion object CREATOR : Parcelable.Creator<SavedState> {
            override fun createFromParcel(`in`: Parcel): SavedState = SavedState(`in`)

            override fun newArray(size: Int): Array<SavedState?> = arrayOfNulls(size)
        }
    }
}
