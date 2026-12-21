package com.zakponeck.tumusicflow.data

/** EPG XMLTV del usuario: programa actual/siguiente por canal (tvg-id o nombre). */
object EpgParser {
    data class Prog(val startMs: Long, val stopMs: Long, val title: String)
    private fun parseTime(s: String): Long {
        // XMLTV: yyyyMMddHHmmss +zzzz (zona opcional)
        val digits = s.takeWhile { it.isDigit() }
        if (digits.length < 14) return 0L
        val fmt = java.text.SimpleDateFormat("yyyyMMddHHmmss", java.util.Locale.US)
        fmt.timeZone = java.util.TimeZone.getTimeZone("UTC")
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
            Regex("$name\\s*=\\s*[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE)
                .find(attrs)?.groupValues?.get(1)?.trim().orEmpty()
        fun decode(s: String): String = s.replace("&lt;", "<").replace("&gt;", ">")
            .replace("&quot;", "\"").replace("&apos;", "'").replace("&#39;", "'")
            .replace("&amp;", "&")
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
                ?.replace(Regex("<[^>]+>"), "")?.let { decode(it) }?.trim()?.take(160).orEmpty()
            if (title.isBlank()) continue
            out.getOrPut(key) { mutableListOf() } += Prog(parseTime(start), parseTime(stop), title)
            total++
        }
        out.values.forEach { it.sortBy { p -> p.startMs } }
        return out
    }
    fun nowNext(map: Map<String, List<Prog>>, tvgId: String, name: String, nowMs: Long = System.currentTimeMillis()): String {
        val list = map[tvgId.trim().lowercase()] ?: map[name.trim().lowercase()] ?: return ""
        val now = nowMs
        val cur = list.firstOrNull { now in it.startMs until it.stopMs }
        val next = list.firstOrNull { it.startMs > now }
        val fmt = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
        return listOfNotNull(
            cur?.let { "▶ ${it.title}" },
            next?.let { "⏭ ${fmt.format(java.util.Date(it.startMs))} ${it.title}" }
        ).joinToString(" · ")
    }
}
