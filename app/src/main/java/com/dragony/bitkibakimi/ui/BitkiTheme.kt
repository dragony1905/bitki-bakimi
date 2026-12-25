package com.dragony.bitkibakimi.ui

import android.app.Activity
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import com.dragony.bitkibakimi.data.BitkiPrefs
import com.dragony.bitkibakimi.R

/** Maps the shared [BitkiPrefs] choices (look and accent) to the app's theme overlays. */
internal object BitkiTheme {

    private fun accentOverlay(id: String): Int = when (id) {
        "leaf" -> R.style.ThemeOverlay_Bitki_Leaf
        "ocean" -> R.style.ThemeOverlay_Bitki_Ocean
        "teal" -> R.style.ThemeOverlay_Bitki_Teal
        "lavender" -> R.style.ThemeOverlay_Bitki_Lavender
        "rose" -> R.style.ThemeOverlay_Bitki_Rose
        "sunset" -> R.style.ThemeOverlay_Bitki_Sunset
        else -> R.style.ThemeOverlay_Bitki_Leaf
    }

    /** Call before super.onCreate so the views are inflated with the right colors. */
    fun apply(activity: Activity) {
        val theme = activity.theme
        theme.applyStyle(accentOverlay(BitkiPrefs.accent(activity)), true)
        when (BitkiPrefs.themeMode(activity)) {
            "black" -> theme.applyStyle(R.style.ThemeOverlay_Bitki_Black, true)
            "white" -> theme.applyStyle(R.style.ThemeOverlay_Bitki_White, true)
        }
    }
}

/**
 * Base for the app's screens: applies the accent / plain overlays, draws edge-to-edge, and
 * recreates itself when the look was changed in Settings.
 */
abstract class BitkiBaseActivity : AppCompatActivity() {

    private var themeStamp: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        BitkiTheme.apply(this)
        themeStamp = BitkiPrefs.stamp(this)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            val light = !bitkiIsNight()
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
    }

    override fun onResume() {
        super.onResume()
        val now = BitkiPrefs.stamp(this)
        if (themeStamp != null && themeStamp != now) {
            themeStamp = now
            recreate()
        }
    }
}
