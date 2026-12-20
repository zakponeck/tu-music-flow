package com.zakponeck.tumusicflow.cloud

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class CloudProvider(val id: String, val label: String, val icon: String) {
    DRIVE("drive", "Google Drive", "☁"),
    DROPBOX("dropbox", "Dropbox", "📦"),
    ONEDRIVE("onedrive", "OneDrive", "☁"),
    BOX("box", "Box", "🗃"),
    PCLOUD("pcloud", "pCloud", "☁"),
    WEBDAV("webdav", "WebDAV / Nextcloud", "🌐")
}

/**
 * Tokens OAuth cifrados con una llave AES-GCM del Android Keystore.
 * Nunca guarda la contraseña de la cuenta. Los client_id/app key son
 * identificadores públicos de la app registrada por el usuario; el secreto
 * de Box (si Box lo exige) también queda cifrado aquí y nunca en el repo.
 */
object CloudStore {
    private const val PREFS = "tu_music_flow_cloud"
    private const val ALIAS = "tmf_cloud_tokens"

    @Volatile private var cache: MutableMap<String, String> = mutableMapOf()

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val iv = cipher.iv
        val data = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(iv, Base64.NO_WRAP) + "." + Base64.encodeToString(data, Base64.NO_WRAP)
    }

    private fun decrypt(raw: String): String? = runCatching {
        val parts = raw.split(".", limit = 2)
        if (parts.size != 2) return null
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)))
        String(cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)), Charsets.UTF_8)
    }.getOrNull()

    fun putSecret(ctx: Context, name: String, value: String?) {
        val e = prefs(ctx).edit()
        if (value.isNullOrBlank()) { e.remove("s_$name"); cache.remove(name) }
        else { e.putString("s_$name", encrypt(value)); cache[name] = value }
        e.apply()
    }

    fun secret(ctx: Context, name: String): String? {
        cache[name]?.let { return it }
        val raw = prefs(ctx).getString("s_$name", null) ?: return null
        val value = decrypt(raw)
        if (value != null) cache[name] = value
        return value
    }

    fun putPlain(ctx: Context, name: String, value: String?) {
        val e = prefs(ctx).edit()
        if (value.isNullOrBlank()) e.remove("p_$name") else e.putString("p_$name", value)
        e.apply()
    }

    fun plain(ctx: Context, name: String): String? = prefs(ctx).getString("p_$name", null)

    fun clientId(ctx: Context, p: CloudProvider): String = plain(ctx, "client_${p.id}").orEmpty()
    fun setClientId(ctx: Context, p: CloudProvider, value: String) = putPlain(ctx, "client_${p.id}", value.trim())

    fun saveTokens(ctx: Context, p: CloudProvider, access: String, refresh: String?, expiresInSec: Long) {
        putSecret(ctx, "access_${p.id}", access)
        if (!refresh.isNullOrBlank()) putSecret(ctx, "refresh_${p.id}", refresh)
        val exp = if (expiresInSec > 0) System.currentTimeMillis() + expiresInSec * 1000 else 0L
        putPlain(ctx, "expires_${p.id}", exp.toString())
    }

    fun accessToken(ctx: Context, p: CloudProvider): String? = secret(ctx, "access_${p.id}")
    fun refreshToken(ctx: Context, p: CloudProvider): String? = secret(ctx, "refresh_${p.id}")
    fun expiresAt(ctx: Context, p: CloudProvider): Long = plain(ctx, "expires_${p.id}")?.toLongOrNull() ?: 0L
    fun isConnected(ctx: Context, p: CloudProvider): Boolean =
        !accessToken(ctx, p).isNullOrBlank() || !refreshToken(ctx, p).isNullOrBlank()

    fun disconnect(ctx: Context, p: CloudProvider) {
        putSecret(ctx, "access_${p.id}", null)
        putSecret(ctx, "refresh_${p.id}", null)
        putPlain(ctx, "expires_${p.id}", null)
        if (p == CloudProvider.WEBDAV) {
            putSecret(ctx, "webdav_pass", null); putPlain(ctx, "webdav_user", null); putPlain(ctx, "webdav_base", null)
        }
    }

    /** Precarga tokens en memoria para que el DataSource ponga la cabecera correcta. */
    fun warmUp(ctx: Context) {
        CloudProvider.values().forEach { accessToken(ctx, it) }
        secret(ctx, "webdav_pass")
    }

    /**
     * Cabecera solo para el proveedor dueño de la URL. Nunca se manda un
     * token de nube a radio ni a otro servidor.
     */
    fun headerForUri(ctx: Context, uri: String): Pair<String, String>? {
        val lower = uri.lowercase()
        fun bearer(p: CloudProvider): Pair<String, String>? =
            accessToken(ctx, p)?.takeIf { it.isNotBlank() }?.let { "Authorization" to "Bearer $it" }
        return when {
            lower.startsWith("https://www.googleapis.com/drive/") -> bearer(CloudProvider.DRIVE)
            lower.startsWith("https://graph.microsoft.com/") -> bearer(CloudProvider.ONEDRIVE)
            lower.startsWith("https://api.box.com/") -> bearer(CloudProvider.BOX)
            else -> {
                val base = plain(ctx, "webdav_base")?.trimEnd('/')
                val user = plain(ctx, "webdav_user")
                val pass = secret(ctx, "webdav_pass")
                if (!base.isNullOrBlank() && !user.isNullOrBlank() && !pass.isNullOrBlank() &&
                    (uri == base || uri.startsWith("$base/"))) {
                    val basic = Base64.encodeToString("$user:$pass".toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
                    "Authorization" to "Basic $basic"
                } else null
            }
        }
    }
}
