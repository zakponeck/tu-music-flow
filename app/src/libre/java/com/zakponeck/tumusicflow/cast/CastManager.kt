package com.zakponeck.tumusicflow.cast

import android.app.Activity
import android.view.View
import android.widget.Toast
import com.zakponeck.tumusicflow.data.Track

/**
 * Flavor libre (F-Droid): sin Google Play Services ni Cast SDK propietario.
 * Enviar a TV sigue funcionando por DLNA/UPnP (LocalMediaServer + DlnaManager,
 * código propio). Misma API que el CastManager del flavor normal.
 */
object CastManager {
    val disponible: Boolean = false

    fun setupRouteButton(activity: Activity, button: androidx.mediarouter.app.MediaRouteButton) {
        button.visibility = View.GONE
    }

    fun showPicker(activity: Activity, track: Track?) {
        Toast.makeText(
            activity,
            "Chromecast no está en la versión libre; usa DLNA/UPnP 📺",
            Toast.LENGTH_LONG
        ).show()
    }
}
