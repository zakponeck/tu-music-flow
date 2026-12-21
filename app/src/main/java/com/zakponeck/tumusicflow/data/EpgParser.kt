package com.zakponeck.tumusicflow.data

/** EPG XMLTV del usuario: programa actual/siguiente por canal (tvg-id o nombre). */
object EpgParser {
    private val fmtHora = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
    data class Prog(val startMs: Long, val stopMs: Long, val title: String)
    private fun parseTime(s: String): Long {
        // XMLTV: yyyyMMddHHmmss +zzzz (zona opcional)
        val digits = s.takeWhile { it.isDigit() }
        if (digits.length < 14) return 0L
        val fmt = java.text.SimpleDateFormat("yyyyMMddHHmmss", java.util.Locale.US)
        fmt.timeZone = java.util.TimeZone.getTimeZone("UTC"); fmt.isLenient = false
        var ms = runCatching { fmt.parse(digits.take(14))!!.time }.getOrDefault(0L)
        val tz = Regex("([+-])(\\d{2})(\\d{2})").find(s)
        if (tz != null) {
            val off = (tz.groupValues[2].toInt() * 60 + tz.groupValues[3].toInt()) * 60_000L
            ms += if (tz.groupValues[1] == "+") -off else off
        } else {
            // Sin zona: se interpreta en hora local del teléfono.
            ms -= java.util.TimeZone.getDefault().getOffset(ms)
        }
        return ms
    }
    fun parse(xml: String): Map<String, List<Prog>> {
        val out = mutableMapOf<String, MutableList<Prog>>()
        fun attr(attrs: String, name: String): String =
            Regex("(?<![-\\w])$name\\s*=\\s*[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE)
                .find(attrs)?.groupValues?.get(1)?.trim().orEmpty()
        fun decode(s0: String): String {
            val cdata = mutableListOf<String>()
            var s = Regex("<!\\[CDATA\\[(.*?)\\]\\]>", RegexOption.DOT_MATCHES_ALL).replace(s0) {
                cdata += it.groupValues[1]; "\u0000${cdata.lastIndex}\u0000"
            }
            s = Regex("&#(x[0-9a-fA-F]+|\\d+);").replace(s) { m ->
                val v = m.groupValues[1]
                val code = if (v.startsWith("x", true)) v.drop(1).toIntOrNull(16) else v.toIntOrNull()
                code?.takeIf { it in 1..0x10FFFF && it !in 0xD800..0xDFFF }?.let { String(Character.toChars(it)) } ?: m.value
            }
            s = s.replace(Regex("<[^>]+>"), "")
            s = s.replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")
            cdata.forEachIndexed { i, v -> s = s.replace("\u0000$i\u0000", v.replace("&#38;", "&").replace("&amp;", "&")) }
            return s
        }
        val re = Regex("<programme\\b([^>]*)>(.*?)</programme>",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        var total = 0
        for (m in re.findAll(xml.take(20_000_000))) {
            if (total >= 20000) break
            val start = attr(m.groupValues[1], "start"); val stop = attr(m.groupValues[1], "stop")
            val key = attr(m.groupValues[1], "channel").lowercase()
            if (start.isBlank() || stop.isBlank() || key.isBlank()) continue
            val title = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                .find(m.groupValues[2])?.groupValues?.get(1)
                ?.let { decode(it) }?.trim()?.take(160).orEmpty()
            if (title.isBlank()) continue
            val ini = parseTime(start); val fin = parseTime(stop)
            if (ini <= 0L || fin <= ini) continue
            out.getOrPut(key) { mutableListOf() } += Prog(ini, fin, title)
            total++
        }
        out.values.forEach { it.sortBy { p -> p.startMs } }
        return out
    }
    fun nowNext(map: Map<String, List<Prog>>, tvgId: String, name: String, nowMs: Long = System.currentTimeMillis()): String {
        val list = map[tvgId.trim().lowercase()] ?: map[name.trim().lowercase()] ?: return ""
        val now = nowMs
        // Lista ordenada por inicio: búsqueda binaria, no escaneo por fila.
        var idx = list.binarySearchBy(now) { it.startMs }
        if (idx < 0) idx = -idx - 2
        val cur = list.getOrNull(idx)?.takeIf { now in it.startMs until it.stopMs }
            ?: list.getOrNull(idx - 1)?.takeIf { now in it.startMs until it.stopMs }
        val next = list.getOrNull(idx + 1)?.takeIf { it.startMs > now }
            ?: list.firstOrNull { it.startMs > now }
        val fmt = fmtHora
        return listOfNotNull(
            cur?.let { "▶ ${it.title}" },
            next?.let { "⏭ ${synchronized(fmt) { fmt.format(java.util.Date(it.startMs)) }} ${it.title}" }
        ).joinToString(" · ")
    }
}
