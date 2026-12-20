package com.zakponeck.tumusicflow.cloud

import android.app.Activity
import android.content.Intent
import androidx.activity.result.IntentSenderRequest

/**
 * Flavor libre (F-Droid): sin Google Play Services, así que no hay Google
 * Identity Services. Drive por OAuth en navegador queda como límite honesto
 * de esta primera versión libre: Google exige el esquema invertido del
 * client ID registrado (no puede ir fijo en el manifest para cada usuario)
 * y un cliente Android va ligado a la firma, que en F-Droid no es la de
 * Brandon. Las demás nubes (Dropbox, OneDrive, Box, pCloud, WebDAV/
 * Nextcloud) sí inician sesión por navegador en esta versión.
 */
object DriveAuth {
    val requiereClientId: Boolean = false

    val ayuda: String =
        "En la versión libre (F-Droid) Google Drive todavía no puede iniciar " +
        "sesión: el inicio oficial de Google usa Google Play Services y esta " +
        "versión no lo incluye.\n\n" +
        "Lo que sí funciona aquí: Dropbox, OneDrive, Box, pCloud y " +
        "WebDAV/Nextcloud con inicio de sesión oficial en el navegador, " +
        "además de toda tu música local, radio y DLNA.\n\n" +
        "Si necesitas Drive, usa la versión normal de Tu Music Flow."

    fun iniciar(
        activity: Activity,
        lanzarResolucion: (IntentSenderRequest) -> Unit,
        onToken: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        onError("Google Drive no inicia sesión en la versión libre; usa otra nube o WebDAV")
    }

    fun tokenDeResultado(activity: Activity, data: Intent): String? = null
}
