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
package com.hippo.ehviewer

import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import com.hippo.util.isAtLeastT
import java.util.Locale

/**
 * Before Android 13 the language chosen in the app is only applied to activities,
 * every other context, such as the application and the services, keeps the system one.
 * This makes them follow the chosen language as well.
 */
object AppLocale {
    private const val SYSTEM = "system"

    private fun localeOf(language: String?): Locale? = language?.takeIf { it != SYSTEM }?.let(Locale::forLanguageTag)

    /** Applies [language], the saved one if it is null, to the resources of the application. */
    @Suppress("DEPRECATION", "UsePropertyAccessSyntax")
    fun apply(app: Context, language: String? = Settings.appLanguage) {
        // The system does it from Android 13 on
        if (isAtLeastT) return
        val locale = localeOf(language) ?: return
        val resources = app.resources
        val config = Configuration(resources.configuration).apply { setLocales(LocaleList(locale)) }
        resources.updateConfiguration(config, resources.displayMetrics)
    }

    /** A context that uses the chosen language, for components that get their own context from the system. */
    @Suppress("UsePropertyAccessSyntax")
    fun wrap(base: Context): Context {
        if (isAtLeastT) return base
        val locale = localeOf(Settings.appLanguage) ?: return base
        val config = Configuration(base.resources.configuration).apply { setLocales(LocaleList(locale)) }
        return base.createConfigurationContext(config)
    }
}
