package com.localagent
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder

/** Accès Internet de l'agent (désactivé par défaut, réglage dans « Modèles et réglages »). */
object WebTools {
    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10000; c.readTimeout = 15000
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Android) LocalAgent")
        return c.inputStream.bufferedReader().use { it.readText().take(400000) }
    }

    private fun strip(html: String): String = html
        .replace(Regex("(?is)<(script|style|nav|footer|header)[^>]*>.*?</\\1>"), " ")
        .replace(Regex("(?s)<[^>]+>"), " ")
        .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&#x27;", "'")
        .replace(Regex("\\s+"), " ").trim()

    /** Texte d'une page web (tronqué). */
    fun fetch(url: String): String {
        require(url.startsWith("http://") || url.startsWith("https://")) { "URL invalide" }
        return strip(get(url)).take(1800)
    }

    /** Quatre premiers résultats d'une recherche DuckDuckGo. */
    fun search(q: String): String {
        val html = get("https://html.duckduckgo.com/html/?q=" + URLEncoder.encode(q, "UTF-8"))
        val re = Regex("class=\"result__a\"[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>.*?class=\"result__snippet\"[^>]*>(.*?)</a>", RegexOption.DOT_MATCHES_ALL)
        val out = re.findAll(html).take(4).mapIndexed { i, m ->
            var link = m.groupValues[1]
            if (link.contains("uddg=")) link = URLDecoder.decode(link.substringAfter("uddg=").substringBefore("&"), "UTF-8")
            else if (link.startsWith("//")) link = "https:$link"
            "${i + 1}. ${strip(m.groupValues[2])} — $link\n   ${strip(m.groupValues[3]).take(200)}"
        }.toList()
        return if (out.isEmpty()) "aucun résultat" else out.joinToString("\n")
    }
}
