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
package com.hippo.ehviewer.ui

import android.os.Bundle
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.webkit.WebView
import androidx.activity.BackEventCompat
import androidx.annotation.StringRes
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.drawToBitmap
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.FragmentTransaction
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.NavigationEventTransitionState
import androidx.transition.Fade
import com.google.android.material.snackbar.Snackbar
import com.hippo.ehviewer.R
import com.hippo.ehviewer.ui.fragment.BasePreferenceFragment
import com.hippo.ehviewer.ui.fragment.SettingsFragment
import com.hippo.ehviewer.ui.scene.BaseScene
import com.hippo.util.isAtLeastU

class SettingsActivity : EhActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_preference)
        setSupportActionBar(findViewById(R.id.toolbar))
        val bar = supportActionBar
        bar?.setDisplayHomeAsUpEnabled(true)
        if (isAtLeastU) {
            val preview = SettingsBackPreview()
            supportFragmentManager.registerFragmentLifecycleCallbacks(preview, false)
            supportFragmentManager.addOnBackStackChangedListener(preview)
        }
        if (savedInstanceState == null) {
            supportFragmentManager
                .beginTransaction()
                .setTransition(FragmentTransaction.TRANSIT_FRAGMENT_MATCH_ACTIVITY_OPEN)
                .replace(R.id.fragment, SettingsFragment())
                .commitAllowingStateLoss()
        }
    }

    private inner class SettingsBackPreview :
        FragmentManager.FragmentLifecycleCallbacks(),
        FragmentManager.OnBackStackChangedListener {
        private var originalTitle: CharSequence? = null

        override fun onFragmentViewCreated(fm: FragmentManager, f: Fragment, v: View, savedInstanceState: Bundle?) {
            if (f.id != R.id.fragment) return
            (v as? ViewGroup)?.isTransitionGroup = true
        }

        override fun onBackStackChangeStarted(fragment: Fragment, pop: Boolean) {
            if (!pop || fragment.id != R.id.fragment) return
            // Moving the outgoing view into Fade's overlay can briefly blank WebView's surface.
            val root = fragment.view
            if (root != null && root.isLaidOut && root.findViewById<WebView>(R.id.webview) != null) {
                root.foreground = root.drawToBitmap().toDrawable(resources)
            }
            // Button back can start and commit before a seekable transition's first frame.
            val state = navigationEventDispatcher.transitionState.value as? NavigationEventTransitionState.InProgress
            val edge = state?.latestEvent?.swipeEdge
            val swipe = edge == NavigationEvent.EDGE_LEFT || edge == NavigationEvent.EDGE_RIGHT
            fun fade(mode: Int) = object : Fade(mode) {
                override fun isSeekingSupported() = swipe
            }.setDuration(150).setInterpolator(LinearInterpolator())
            fragment.returnTransition = fade(Fade.OUT)
            fragment.reenterTransition = fade(Fade.IN)
        }

        override fun onFragmentResumed(fm: FragmentManager, f: Fragment) {
            val root = f.view ?: return
            if (root.findViewById<WebView>(R.id.webview) != null) root.foreground = null
        }

        override fun onBackStackChangeProgressed(backEvent: BackEventCompat) {
            if (backEvent.progress < 0.5f) {
                restoreTitle()
            } else if (originalTitle == null) {
                val parent = supportFragmentManager.findFragmentById(R.id.fragment) as? BasePreferenceFragment ?: return
                originalTitle = title
                setTitle(parent.fragmentTitle)
            }
        }

        private fun restoreTitle() {
            title = originalTitle ?: return
            originalTitle = null
        }

        override fun onBackStackChangeCancelled() = restoreTitle()

        override fun onBackStackChangeCommitted(fragment: Fragment, pop: Boolean) {
            originalTitle = null
        }

        override fun onBackStackChanged() = Unit
    }

    fun showTip(@StringRes id: Int, length: Int) {
        showTip(getString(id), length)
    }

    fun showTip(message: CharSequence?, length: Int) {
        if (message == null) return
        Snackbar.make(
            findViewById(R.id.snackbar),
            message,
            if (length == BaseScene.LENGTH_LONG) Snackbar.LENGTH_LONG else Snackbar.LENGTH_SHORT,
        ).show()
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            onBackPressedDispatcher.onBackPressed()
            return true
        }
        return super.onOptionsItemSelected(item)
    }
}
