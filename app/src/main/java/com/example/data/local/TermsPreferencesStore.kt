package com.example.data.local

import android.content.Context

/**
 * Persists whether the user opted to hide the startup Terms of Use & Disclaimer splash screen.
 */
class TermsPreferencesStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun shouldShowSplashOnLaunch(): Boolean = !prefs.getBoolean(KEY_HIDE_SPLASH_ON_LAUNCH, false)

    fun setHideSplashOnLaunch(hide: Boolean) {
        prefs.edit().putBoolean(KEY_HIDE_SPLASH_ON_LAUNCH, hide).apply()
    }

    companion object {
        private const val PREFS_NAME = "scanshop_terms_prefs"
        private const val KEY_HIDE_SPLASH_ON_LAUNCH = "hide_splash_on_launch_v1"
    }
}
