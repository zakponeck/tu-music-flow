package com.zakponeck.tumusicflow.data

/**
 * Saneado de URLs que salen en la copia de seguridad / sincronización.
 *
 * La copia puede acabar en un archivo compartido o en la nube del usuario:
 * nunca debe llevar credenciales incrustadas (usuario:contraseña@), tokens
 * en la consulta ni fragmentos con claves. Se conserva la dirección útil
 * (esquema, host, ruta y parámetros inocuos) para que radios y podcasts
 * públicos sigan restaurándose; lo que dependía del token pedirá
 * reimportarse, y eso es preferible a filtrarlo.
 */
object BackupUrl {
    private val PARAMS_SECRETOS = setOf(
        "token", "access_token", "refresh_token", "auth", "authorization",
        "key", "api_key", "apikey", "api-key", "password", "passwd", "pwd",
        "pass", "secret", "signature", "sig", "session", "cookie",
        "credential", "credentials", "expires", "expiry", "exp",
        "username", "user", "login", "pin", "code", "hash"
    )
    private val URL_EN_TEXTO = Regex("""(?i)\b(?:https?|rtsp)://[^\s"'<>]+""")

    /** Quita credenciales, parámetros secretos y fragmento de una URL. */
    fun sanitizar(valor: String): String {
        val v = valor.trim()
        val schemeEnd = v.indexOf("://")
        if (schemeEnd <= 0) return valor
        val scheme = v.substring(0, schemeEnd).lowercase()
        if (scheme !in setOf("http", "https", "rtsp")) return valor
        var resto = v.substring(schemeEnd + 3)
        // Fragmento fuera: puede llevar claves (#token=…) y no sirve al restaurar.
        resto = resto.substringBefore('#')
        val queryAt = resto.indexOf('?')
        val antesQuery = if (queryAt >= 0) resto.substring(0, queryAt) else resto
        val query = if (queryAt >= 0) resto.substring(queryAt + 1) else ""
        // Autoridad = hasta la primera '/'; ahí puede ir usuario:clave@host.
        val slash = antesQuery.indexOf('/')
        val autoridad = if (slash >= 0) antesQuery.substring(0, slash) else antesQuery
        val ruta = if (slash >= 0) antesQuery.substring(slash) else ""
        val host = autoridad.substringAfterLast('@')
        val paramsSeguros = query.split('&').filter { par ->
            if (par.isBlank()) return@filter false
            val nombre = par.substringBefore('=').trim().lowercase()
                .replace("%5f", "_").replace("+", "_")
            nombre !in PARAMS_SECRETOS &&
                PARAMS_SECRETOS.none { nombre.endsWith("_$it") || nombre.startsWith("${it}_") }
        }
        return buildString {
            append(scheme).append("://").append(host).append(ruta)
            if (paramsSeguros.isNotEmpty()) append('?').append(paramsSeguros.joinToString("&"))
        }
    }

    /** Sanea cada URL dentro de un texto (lista M3U, feeds RSS, etc.). */
    fun sanitizarTexto(texto: String): String =
        URL_EN_TEXTO.replace(texto) { m -> sanitizar(m.value) }

    /** ¿La pista es un canal IPTV? Esos no viajan en copia/sync. */
    fun esCanalIptv(isRadio: Boolean, isVideo: Boolean): Boolean = isRadio && isVideo
}
