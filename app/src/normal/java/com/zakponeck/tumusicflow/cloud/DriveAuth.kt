package com.zakponeck.tumusicflow.cloud

import android.app.Activity
import android.content.Intent
import androidx.activity.result.IntentSenderRequest
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope

/**
 * Flavor normal: Google Drive con Google Identity Services oficial.
 * La app nunca ve la contraseña; Google pide cuenta y permisos.
 */
object DriveAuth {
    /** En normal no hace falta pegar client ID: Identity usa paquete + firma. */
    val requiereClientId: Boolean = false

    val ayuda: String =
        "Google Drive usa Google Identity Services oficial.\n\n" +
        "Configuración única en Google Cloud Console:\n" +
        "1. Crea un proyecto y activa Google Drive API.\n" +
        "2. Pantalla de consentimiento OAuth: externa, agrega tu correo como usuario de prueba.\n" +
        "3. Credenciales → ID de cliente OAuth → Android.\n" +
        "4. Paquete: com.zakponeck.tumusicflow\n" +
        "5. Huella SHA-1 de firma: B7:B4:4E:A1:14:84:B5:E2:C7:0A:EE:43:AA:A3:15:8C:72:5A:0D:24\n" +
        "6. Vuelve aquí e inicia sesión: Google pide tu cuenta y permisos " +
        "drive.readonly + drive.file para sync de listas. La app nunca ve tu contraseña."

    fun iniciar(
        activity: Activity,
        lanzarResolucion: (IntentSenderRequest) -> Unit,
        onToken: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        val request = AuthorizationRequest.builder()
            .setRequestedScopes(
                listOf(
                    Scope("https://www.googleapis.com/auth/drive.readonly"),
                    Scope("https://www.googleapis.com/auth/drive.file")
                )
            )
            .build()
        Identity.getAuthorizationClient(activity).authorize(request)
            .addOnSuccessListener { result ->
                val token = result.accessToken
                if (result.hasResolution()) {
                    val pending = result.pendingIntent
                    if (pending != null) {
                        lanzarResolucion(IntentSenderRequest.Builder(pending.intentSender).build())
                    } else onError("Google Drive: no se pudo abrir el inicio de sesión")
                } else if (!token.isNullOrBlank()) {
                    onToken(token)
                } else onError("Google Drive no devolvió token")
            }
            .addOnFailureListener { e ->
                onError("Google Drive: ${e.message ?: "revisa la configuración OAuth"}")
            }
    }

    /** Token del resultado que vuelve por el launcher de resolución. */
    fun tokenDeResultado(activity: Activity, data: Intent): String? =
        Identity.getAuthorizationClient(activity)
            .getAuthorizationResultFromIntent(data).accessToken
}
