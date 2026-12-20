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
package com.hippo.ehviewer.ui.scene

import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.hippo.ehviewer.R
import com.hippo.ehviewer.client.EhClient
import com.hippo.ehviewer.client.EhRequest
import com.hippo.scene.Announcer
import com.hippo.util.ExceptionUtils
import com.hippo.view.ViewTransition
import kotlinx.coroutines.DelicateCoroutinesApi

/**
 * Only show a progress with jobs in background
 */
class ProgressScene : BaseScene() {
    private var valid = false
    private var error: String? = null
    private var action: String? = null
    private var gid: Long = 0
    private var pToken: String? = null
    private var page = 0
    private var tip: TextView? = null
    private var viewTransition: ViewTransition? = null

    override fun needShowLeftDrawer(): Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            onInit()
        } else {
            onRestore(savedInstanceState)
        }
    }

    @OptIn(DelicateCoroutinesApi::class)
    private fun doJobs(): Boolean {
        val context = context ?: return false
        mainActivity ?: return false
        val token = pToken ?: return false
        if (action == ACTION_GALLERY_TOKEN && gid != -1L && page != -1) {
            EhRequest().apply {
                setMethod(EhClient.METHOD_GET_GALLERY_TOKEN)
                setArgs(gid, token, page)
                setCallback(GetGalleryTokenListener(context))
            }.enqueue()
            return true
        }
        return false
    }

    private fun handleArgs(args: Bundle?): Boolean {
        args ?: return false
        action = args.getString(KEY_ACTION)
        if (action == ACTION_GALLERY_TOKEN) {
            gid = args.getLong(KEY_GID, -1)
            pToken = args.getString(KEY_PTOKEN, null)
            page = args.getInt(KEY_PAGE, -1)
            return gid != -1L && pToken != null && page != -1
        }
        return false
    }

    private fun onInit() {
        valid = handleArgs(arguments) && doJobs()
        if (!valid) {
            error = getString(R.string.error_something_wrong_happened)
        }
    }

    private fun onRestore(savedInstanceState: Bundle) {
        valid = savedInstanceState.getBoolean(KEY_VALID)
        error = savedInstanceState.getString(KEY_ERROR)
        action = savedInstanceState.getString(KEY_ACTION)
        gid = savedInstanceState.getLong(KEY_GID, -1)
        pToken = savedInstanceState.getString(KEY_PTOKEN, null)
        page = savedInstanceState.getInt(KEY_PAGE, -1)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.apply {
            putBoolean(KEY_VALID, valid)
            putString(KEY_ERROR, error)
            putString(KEY_ACTION, action)
            putLong(KEY_GID, gid)
            putString(KEY_PTOKEN, pToken)
            putInt(KEY_PAGE, page)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val view = inflater.inflate(R.layout.scene_progress, container, false)
        val progress = view.findViewById<View>(R.id.progress)
        val tipView = view.findViewById<TextView>(R.id.tip).apply {
            ContextCompat.getDrawable(requireContext(), R.drawable.big_sad_pandroid)?.let { drawable ->
                drawable.setBounds(0, 0, drawable.intrinsicWidth, drawable.intrinsicHeight)
                setCompoundDrawables(null, drawable, null, null)
            }
            setOnClickListener {
                if (doJobs()) {
                    valid = true
                    viewTransition?.showView(0, true)
                }
            }
            text = error
        }
        tip = tipView
        viewTransition = ViewTransition(progress, tipView).apply {
            showView(if (valid) 0 else 1, false)
        }
        return view
    }

    override fun onDestroyView() {
        super.onDestroyView()
        tip = null
        viewTransition = null
    }

    private fun onGetGalleryTokenSuccess(result: String) {
        val args = Bundle().apply {
            putString(GalleryDetailScene.KEY_ACTION, GalleryDetailScene.ACTION_GID_TOKEN)
            putLong(GalleryDetailScene.KEY_GID, gid)
            putString(GalleryDetailScene.KEY_TOKEN, result)
            putInt(GalleryDetailScene.KEY_PAGE, page)
        }
        startScene(Announcer(GalleryDetailScene::class.java, args))
        finish()
    }

    private fun onGetGalleryTokenFailure(e: Exception) {
        valid = false
        context ?: return
        val transition = viewTransition ?: return
        val tipView = tip ?: return
        error = ExceptionUtils.getReadableString(e)
        transition.showView(1)
        tipView.text = error
    }

    private inner class GetGalleryTokenListener(
        context: Context,
    ) : EhCallback<ProgressScene, String>(context) {
        override fun onSuccess(result: String) {
            onGetGalleryTokenSuccess(result)
        }

        override fun onFailure(e: Exception) {
            onGetGalleryTokenFailure(e)
        }

        override fun onCancel() {}
    }

    companion object {
        const val KEY_ACTION = "action"
        const val ACTION_GALLERY_TOKEN = "gallery_token"
        const val KEY_GID = "gid"
        const val KEY_PTOKEN = "ptoken"
        const val KEY_PAGE = "page"
        private const val KEY_VALID = "valid"
        private const val KEY_ERROR = "error"
    }
}
