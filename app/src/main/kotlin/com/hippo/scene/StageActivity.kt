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
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.View
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedCallback
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentTransaction
import androidx.lifecycle.Lifecycle
import com.hippo.ehviewer.R
import com.hippo.ehviewer.ui.EhActivity
import com.hippo.scene.SceneFragment.LaunchMode
import com.hippo.yorozuya.IntIdGenerator
import java.util.concurrent.atomic.AtomicInteger

abstract class StageActivity : EhActivity() {
    private val sceneTags = ArrayList<String>()
    private val delayedSceneTags = ArrayList<String>()
    private val idGenerator = AtomicInteger()
    private val sceneViewComparator = SceneViewComparator()
    private var stageId = IntIdGenerator.INVALID_ID
    abstract val containerViewId: Int

    /**
     * @return `true` for start scene
     */
    private fun startSceneFromIntent(intent: Intent): Boolean {
        val clazzStr = intent.getStringExtra(KEY_SCENE_NAME) ?: return false
        val clazz: Class<*> = try {
            Class.forName(clazzStr)
        } catch (e: ClassNotFoundException) {
            Log.e(TAG, "Can't find class $clazzStr", e)
            return false
        }
        val args = intent.getBundleExtra(KEY_SCENE_ARGS)
        val announcer = onStartSceneFromIntent(clazz, args) ?: return false
        startScene(announcer)
        return true
    }

    /**
     * Start scene from `Intent`, it might be not safe,
     * Correct it here.
     *
     * @return `null` for do not start scene
     */
    protected open fun onStartSceneFromIntent(clazz: Class<*>, args: Bundle?): Announcer? = Announcer(clazz, args)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (ACTION_START_SCENE != intent.action || !startSceneFromIntent(intent)) {
            onUnrecognizedIntent(intent)
        }
    }

    protected abstract val launchAnnouncer: Announcer?

    /**
     * Can't recognize intent in first time `onCreate` and `onNewIntent`,
     * null included.
     */
    protected open fun onUnrecognizedIntent(intent: Intent?) {}

    /**
     * Call `setContentView` here. Do **NOT** call `startScene` here
     */
    protected abstract fun onCreate2(savedInstanceState: Bundle?)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) {
            stageId = savedInstanceState.getInt(KEY_STAGE_ID, IntIdGenerator.INVALID_ID)
            val list = savedInstanceState.getStringArrayList(KEY_SCENE_TAG_LIST)
            if (list != null) {
                sceneTags.addAll(list)
                delayedSceneTags.addAll(list)
            }
            idGenerator.lazySet(savedInstanceState.getInt(KEY_NEXT_ID))
        }
        if (stageId == IntIdGenerator.INVALID_ID) {
            (applicationContext as SceneApplication).registerStageActivity(this)
        } else {
            (applicationContext as SceneApplication).registerStageActivity(this, stageId)
        }

        // Create layout
        onCreate2(savedInstanceState)
        onBackPressedDispatcher.addCallback(this, sceneBack)
        updateBackHandling()
        val intent = intent
        if (savedInstanceState == null) {
            if (intent != null) {
                val action = intent.action
                if (Intent.ACTION_MAIN == action) {
                    val announcer = launchAnnouncer
                    if (announcer != null) {
                        startScene(announcer)
                        return
                    }
                } else if (ACTION_START_SCENE == action) {
                    if (startSceneFromIntent(intent)) {
                        return
                    }
                }
            }

            // Can't recognize intent
            onUnrecognizedIntent(intent)
        }
    }

    override fun onPause() {
        finishPreview()
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        finishPreview()
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_STAGE_ID, stageId)
        outState.putStringArrayList(KEY_SCENE_TAG_LIST, sceneTags)
        outState.putInt(KEY_NEXT_ID, idGenerator.getAndIncrement())
    }

    override fun onDestroy() {
        super.onDestroy()
        (applicationContext as SceneApplication).unregisterStageActivity(stageId)
    }

    open fun onSceneViewCreated(scene: SceneFragment, savedInstanceState: Bundle?) {
        updateBackHandling()
    }

    open fun onSceneViewDestroyed(scene: SceneFragment) {}

    fun onSceneDestroyed(scene: SceneFragment) {
        delayedSceneTags.remove(scene.tag)
    }

    internal fun onRegister(id: Int) {
        stageId = id
    }

    internal fun onUnregister() {}

    protected open fun onTransactScene() {
        updateBackHandling()
    }

    val sceneCount: Int
        get() = sceneTags.size

    private fun getSceneLaunchMode(clazz: Class<*>): Int = launchModes[clazz] ?: throw RuntimeException("Not register ${clazz.name}")

    private fun newSceneInstance(clazz: Class<*>): SceneFragment = try {
        clazz.getDeclaredConstructor().newInstance() as SceneFragment
    } catch (e: InstantiationException) {
        throw IllegalStateException("Can't instance ${clazz.name}", e)
    } catch (e: IllegalAccessException) {
        throw IllegalStateException(
            "The constructor of " +
                clazz.name + " is not visible",
            e,
        )
    } catch (e: ClassCastException) {
        throw IllegalStateException("${clazz.name} can not cast to scene", e)
    }

    private fun FragmentTransaction.addScene(scene: SceneFragment) {
        val tag = idGenerator.getAndIncrement().toString()
        sceneTags.add(tag)
        delayedSceneTags.add(tag)
        add(containerViewId, scene, tag)
    }

    protected fun startRootScene(announcer: Announcer) {
        finishPreview()
        val clazz = announcer.clazz
        val existing = when (getSceneLaunchMode(clazz)) {
            SceneFragment.LAUNCH_MODE_SINGLE_TOP -> topScene?.takeIf(clazz::isInstance)
            SceneFragment.LAUNCH_MODE_SINGLE_TASK -> sceneTags.firstNotNullOfOrNull { findSceneByTag(it)?.takeIf(clazz::isInstance) }
            else -> null
        }
        val transaction = supportFragmentManager.beginTransaction()
            .setCustomAnimations(R.anim.scene_open_enter, R.anim.scene_open_exit)
        for (tag in sceneTags) {
            val scene = findSceneByTag(tag) ?: continue
            scene.clearTransitions()
            if (scene !== existing) transaction.remove(scene)
        }
        sceneTags.clear()
        if (existing == null) {
            transaction.addScene(newSceneInstance(clazz).apply { arguments = announcer.args })
        } else {
            sceneTags.add(requireNotNull(existing.tag))
            if (existing.isDetached) transaction.attach(existing)
        }
        transaction.commitAllowingStateLoss()
        onTransactScene()
        if (existing != null) announcer.args?.let(existing::onNewArguments)
    }

    fun startScene(announcer: Announcer, horizontal: Boolean = false) {
        finishPreview()
        val clazz = announcer.clazz
        val args = announcer.args
        val tranHelper = announcer.tranHelper
        val fragmentManager = supportFragmentManager
        val launchMode = getSceneLaunchMode(clazz)

        // Check LAUNCH_MODE_SINGLE_TASK
        if (launchMode == SceneFragment.LAUNCH_MODE_SINGLE_TASK) {
            var i = 0
            val n = sceneTags.size
            while (i < n) {
                val tag = sceneTags[i]
                val fragment = fragmentManager.findFragmentByTag(tag)
                if (fragment == null) {
                    Log.e(TAG, "Can't find fragment with tag: $tag")
                    i++
                    continue
                }
                if (fragment is SceneFragment && clazz.isInstance(fragment)) {
                    val transaction = fragmentManager.beginTransaction()

                    // Use default animation
                    if (horizontal) {
                        transaction.setCustomAnimations(
                            R.anim.scene_open_enter_horizontal,
                            R.anim.scene_open_exit,
                        )
                    } else {
                        transaction.setCustomAnimations(
                            R.anim.scene_open_enter,
                            R.anim.scene_open_exit,
                        )
                    }

                    // Remove top fragments
                    for (j in i + 1 until n) {
                        val topTag = sceneTags[j]
                        val topFragment = fragmentManager.findFragmentByTag(topTag)
                        if (topFragment == null) {
                            Log.e(TAG, "Can't find fragment with tag: $topTag")
                            continue
                        }
                        topFragment.clearTransitions()
                        // Remove it
                        transaction.remove(topFragment)
                    }

                    // Remove tag from index i+1
                    sceneTags.subList(i + 1, sceneTags.size).clear()

                    // Attach fragment
                    if (fragment.isDetached) {
                        fragment.clearTransitions()
                        transaction.attach(fragment)
                    }

                    // Commit
                    transaction.commitAllowingStateLoss()
                    onTransactScene()

                    // New arguments
                    if (args != null) {
                        // TODO Call onNewArguments when view created ?
                        fragment.onNewArguments(args)
                    }
                    return
                }
                i++
            }
        }

        // Get current fragment
        var currentScene: SceneFragment? = null
        if (sceneTags.isNotEmpty()) {
            // Get last tag
            val tag = sceneTags.last()
            val fragment = fragmentManager.findFragmentByTag(tag)
            check(fragment == null || fragment is SceneFragment)
            currentScene = fragment
        }

        if (clazz.isInstance(currentScene) && launchMode == SceneFragment.LAUNCH_MODE_SINGLE_TOP) {
            if (args != null) {
                currentScene?.onNewArguments(args)
            }
            return
        }

        // Create new scene
        val newScene = newSceneInstance(clazz)
        newScene.setArguments(args)

        val transaction = fragmentManager.beginTransaction()
        // Animation
        if (currentScene != null) {
            if (tranHelper == null ||
                !tranHelper.onTransition(
                    this,
                    transaction,
                    currentScene,
                    newScene,
                )
            ) {
                currentScene.clearTransitions()
                newScene.clearTransitions()
                // Set default animation
                if (horizontal) {
                    transaction.setCustomAnimations(
                        R.anim.scene_open_enter_horizontal,
                        R.anim.scene_open_exit,
                    )
                } else {
                    transaction.setCustomAnimations(R.anim.scene_open_enter, R.anim.scene_open_exit)
                }
            }
            // Detach current scene
            if (!currentScene.isDetached) {
                transaction.detach(currentScene)
            } else {
                Log.e(TAG, "Current scene is detached")
            }
        }

        // Add new scene
        transaction.addScene(newScene)

        // Commit
        transaction.commitAllowingStateLoss()
        onTransactScene()

        // Check request
        announcer.requestFrom?.tag?.let {
            newScene.addRequest(it, announcer.requestCode)
        }
    }

    fun getSceneIndex(scene: SceneFragment): Int = getTagIndex(scene.tag)

    private fun getTagIndex(tag: String?): Int = sceneTags.indexOf(tag)

    fun sortSceneViews(views: MutableList<View>) {
        views.sortWith(sceneViewComparator)
    }

    fun finishScene(scene: SceneFragment, transitionHelper: TransitionHelper? = null) {
        finishScene(scene.tag, transitionHelper)
    }

    private fun finishScene(tag: String?, transitionHelper: TransitionHelper?) {
        finishPreview()
        val fragmentManager = supportFragmentManager

        // Get scene
        val scene = fragmentManager.findFragmentByTag(tag)
        if (scene == null) {
            Log.e(TAG, "finishScene: Can't find scene by tag: $tag")
            return
        }

        // Get scene index
        val index = sceneTags.indexOf(tag)
        if (index < 0) {
            Log.e(TAG, "finishScene: Can't find the tag in tag list: $tag")
            return
        }
        if (sceneTags.size == 1) {
            // It is the last fragment, finish Activity now
            Log.i(TAG, "finishScene: It is the last scene, finish activity now")
            finish()
            return
        }
        var next: Fragment? = null
        if (index == sceneTags.lastIndex) {
            // It is first fragment, show the next one
            next = fragmentManager.findFragmentByTag(sceneTags[index - 1])
        }
        val transaction = fragmentManager.beginTransaction()
        if (next != null) {
            if (transitionHelper == null ||
                !transitionHelper.onTransition(
                    this,
                    transaction,
                    scene,
                    next,
                )
            ) {
                scene.clearTransitions()
                next.clearTransitions()
                // Do not show animate if it is not the first fragment
                transaction.setCustomAnimations(0, R.anim.scene_close_exit)
            }
            // Attach fragment
            transaction.attach(next)
        }
        transaction.remove(scene)
        transaction.commitAllowingStateLoss()
        sceneTags.removeAt(index)
        onTransactScene()

        // Return result
        if (scene is SceneFragment) {
            scene.returnResult(this)
        }
    }

    fun refreshTopScene() {
        finishPreview()
        val tag = sceneTags.lastOrNull() ?: return
        val fragmentManager = supportFragmentManager
        val fragment = fragmentManager.findFragmentByTag(tag) ?: return
        fragmentManager.beginTransaction().detach(fragment).commitAllowingStateLoss()
        fragmentManager.beginTransaction().attach(fragment).commitAllowingStateLoss()
    }

    protected open fun localBackAction(): (() -> Unit)? = topScene?.localBackAction()

    internal fun updateBackHandling() {
        sceneBack.isEnabled = sceneCount > 1 || localBackAction() != null
    }

    private var preview: SceneBackPreview? = null
    private val sceneBack = object : OnBackPressedCallback(false) {
        private var gestureScene: SceneFragment? = null
        private var startedLocally = false

        override fun handleOnBackStarted(backEvent: BackEventCompat) {
            finishPreview()
            gestureScene = topScene
            val current = gestureScene ?: return
            startedLocally = localBackAction() != null
            if (startedLocally || sceneCount < 2 || supportFragmentManager.isStateSaved) return
            val previous = findSceneByTag(sceneTags[sceneTags.lastIndex - 1]) ?: return
            val view = current.view ?: return
            if (!previous.isDetached || !view.isLaidOut || view.animation != null) return

            // Keep the stack and the foreground scene intact until the gesture commits.
            previous.isBackPreview = true
            previous.clearTransitions()
            supportFragmentManager.beginTransaction()
                .setReorderingAllowed(true)
                .attach(previous)
                .setMaxLifecycle(previous, Lifecycle.State.STARTED)
                .commitNow()
            view.bringToFront()
            preview = SceneBackPreview(current, previous, ::finishPreview).also { it.seek(backEvent.progress) }
        }

        override fun handleOnBackProgressed(backEvent: BackEventCompat) {
            preview?.seek(backEvent.progress)
        }

        override fun handleOnBackCancelled() {
            gestureScene = null
            preview?.settle(false)
        }

        override fun handleOnBackPressed() {
            val started = gestureScene
            gestureScene = null
            if (preview?.isSettling == true) finishPreview()
            val current = topScene ?: return
            if (started != null && started !== current) return
            val action = localBackAction()
            when {
                action != null -> {
                    finishPreview()
                    action()
                }
                started != null && startedLocally -> return
                preview != null -> preview?.settle(true)
                else -> current.finish(current.backTransition())
            }
        }
    }

    private fun finishPreview() {
        val active = preview ?: return
        preview = null
        active.dispose()
        val previous = active.previous
        val transaction = supportFragmentManager.beginTransaction()
            .setReorderingAllowed(true)
            .setMaxLifecycle(previous, Lifecycle.State.RESUMED)
        if (active.committed) {
            sceneTags.removeAt(sceneTags.lastIndex)
            active.current.clearTransitions()
            previous.isBackPreview = false
            transaction.remove(active.current).commitNow()
            previous.onPreviewCommitted()
            onTransactScene()
            active.current.returnResult(this)
        } else {
            transaction.detach(previous).commitNow()
            previous.isBackPreview = false
        }
    }

    private fun Fragment.clearTransitions() {
        sharedElementEnterTransition = null
        sharedElementReturnTransition = null
        enterTransition = null
        exitTransition = null
    }

    override fun onProvideAssistContent(outContent: AssistContent) {
        super.onProvideAssistContent(outContent)
        val tag = sceneTags.lastOrNull() ?: return
        val fragment = supportFragmentManager.findFragmentByTag(tag)
        if (fragment == null) {
            Log.e(TAG, "onProvideAssistContent: Can't find scene by tag: $tag")
            return
        }
        (fragment as? SceneFragment)?.onProvideAssistContent(outContent)
            ?: Log.e(
                TAG,
                "onProvideAssistContent: The fragment is not SceneFragment",
            )
    }

    fun findSceneByTag(tag: String?): SceneFragment? = supportFragmentManager.findFragmentByTag(tag) as? SceneFragment

    val topScene: SceneFragment?
        get() = sceneTags.lastOrNull()?.let(::findSceneByTag)

    val topSceneClass: Class<*>?
        get() = topScene?.javaClass

    private inner class SceneViewComparator : Comparator<View> {
        private fun getIndex(view: View): Int {
            val o = view.getTag(R.id.fragment_tag)
            return if (o is String) {
                delayedSceneTags.indexOf(o)
            } else {
                -1
            }
        }

        override fun compare(lhs: View, rhs: View): Int = getIndex(lhs) - getIndex(rhs)
    }

    companion object {
        const val ACTION_START_SCENE = "start_scene"
        const val KEY_SCENE_NAME = "stage_activity_scene_name"
        const val KEY_SCENE_ARGS = "stage_activity_scene_args"
        private val TAG = StageActivity::class.java.simpleName
        private const val KEY_STAGE_ID = "stage_activity_stage_id"
        private const val KEY_SCENE_TAG_LIST = "stage_activity_scene_tag_list"
        private const val KEY_NEXT_ID = "stage_activity_next_id"
        private val launchModes = mutableMapOf<Class<*>, Int>()
        fun registerLaunchMode(clazz: Class<*>, @LaunchMode launchMode: Int) {
            check(
                launchMode == SceneFragment.LAUNCH_MODE_STANDARD ||
                    launchMode == SceneFragment.LAUNCH_MODE_SINGLE_TOP ||
                    launchMode == SceneFragment.LAUNCH_MODE_SINGLE_TASK,
            ) { "Invalid launch mode: $launchMode" }
            launchModes[clazz] = launchMode
        }
    }
}
