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
package com.hippo.scene

import android.app.assist.AssistContent
import android.os.Bundle
import android.view.View
import androidx.annotation.IntDef
import androidx.fragment.app.Fragment
import com.hippo.ehviewer.R
import rikka.core.res.resolveDrawable

open class SceneFragment : Fragment() {
    var result: Bundle? = null
    private var resultCode = RESULT_CANCELED
    private val requests = mutableListOf<SceneRequest>()

    open fun onNewArguments(args: Bundle) {}

    fun startScene(announcer: Announcer, horizontal: Boolean) {
        (activity as? StageActivity)?.startScene(announcer, horizontal)
    }

    fun startScene(announcer: Announcer) {
        (activity as? StageActivity)?.startScene(announcer)
    }

    fun finish(transitionHelper: TransitionHelper? = null) {
        (activity as? StageActivity)?.finishScene(this, transitionHelper)
    }

    fun finishStage() {
        val activity = activity
        activity?.finish()
    }

    /**
     * @return negative for error
     */
    val stackIndex: Int
        get() = (activity as? StageActivity)?.getSceneIndex(this) ?: -1

    internal var isBackPreview = false

    // Resolve without changing state: a cancelled gesture must not execute the action.
    open fun localBackAction(): (() -> Unit)? = null

    open fun backTransition(): TransitionHelper? = null

    open fun onPreviewCommitted() {}

    protected fun navigateBack() {
        requireActivity().onBackPressedDispatcher.onBackPressed()
    }

    protected fun updateBackHandling() {
        (activity as? StageActivity)?.updateBackHandling()
    }

    open fun onProvideAssistContent(outContent: AssistContent) {}

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        view.setTag(R.id.fragment_tag, tag)
        view.background = requireActivity().theme.resolveDrawable(android.R.attr.windowBackground)
        // Notify
        (activity as? StageActivity)?.onSceneViewCreated(this, savedInstanceState)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        // Notify
        (activity as? StageActivity)?.onSceneViewDestroyed(this)
    }

    override fun onDestroy() {
        super.onDestroy()
        (activity as? StageActivity)?.onSceneDestroyed(this)
    }

    fun addRequest(requestSceneTag: String, requestCode: Int) {
        requests.add(SceneRequest(requestSceneTag, requestCode))
    }

    fun returnResult(stage: StageActivity) {
        requests.forEach { (sceneTag, requestCode) ->
            stage.findSceneByTag(sceneTag)?.onSceneResult(requestCode, resultCode, result)
        }
        requests.clear()
    }

    protected open fun onSceneResult(requestCode: Int, resultCode: Int, data: Bundle?) {}

    fun setResult(resultCode: Int, result: Bundle?) {
        this.resultCode = resultCode
        this.result = result
    }

    @IntDef(LAUNCH_MODE_STANDARD, LAUNCH_MODE_SINGLE_TOP, LAUNCH_MODE_SINGLE_TASK)
    @Retention(
        AnnotationRetention.SOURCE,
    )
    annotation class LaunchMode

    companion object {
        const val LAUNCH_MODE_STANDARD = 0
        const val LAUNCH_MODE_SINGLE_TOP = 1
        const val LAUNCH_MODE_SINGLE_TASK = 2

        /**
         * Standard scene result: operation canceled.
         */
        const val RESULT_CANCELED = 0

        /**
         * Standard scene result: operation succeeded.
         */
        const val RESULT_OK = -1
    }

    private data class SceneRequest(val sceneTag: String, val requestCode: Int)
}
