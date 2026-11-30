// Adapted from PennyWise (github.com/sarim2000/pennywiseai-tracker), used with its author's permission.
package com.haithamassoli.naqi.i18n

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build

/**
 * This context in the app's own language: the one picked in onboarding or in Settings › Apps › Naqi ›
 * Language (Android 13+, [LocaleManager]).
 *
 * Activities get that language from the system. The application context a worker builds its
 * notifications from is not guaranteed to: a process started for queued work, with no activity, can
 * carry the device's language, so an Arabic user on an English phone got an English "Filtering" bar
 * and an English stage line in the jobs screen. Every string a worker or a notification shows goes
 * through here.
 *
 * The same context when nothing differs (the usual case, and always before Android 13, where the app's
 * language is the device's). The replacement also takes the language's layout direction, which
 * [bidiIsolate]'s callers rely on.
 */
fun Context.inAppLanguage(): Context {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return this
    val appLocales = getSystemService(LocaleManager::class.java)?.applicationLocales ?: return this
    if (appLocales.isEmpty || appLocales == resources.configuration.locales) return this
    // setLocales also sets the layout direction from the first locale.
    return createConfigurationContext(Configuration(resources.configuration).apply { setLocales(appLocales) })
}
