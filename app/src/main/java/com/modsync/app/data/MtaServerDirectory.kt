package com.modsync.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Lista pública de servidores MTA:SA (v1.6) publicada em community.multitheftauto.com.
 *
 * A página traz um bloco `application/ld+json` (schema.org ItemList) com
 * nome, jogadores online e endereço `ip:porta` de cada servidor — bem mais
 * estável que raspar o HTML. Há um fallback por regex caso o bloco mude.
 */
class MtaServerDirectory(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build(),
    private val url: String = DEFAULT_URL,
) {

    suspend fun fetch(): List<MtaServer> = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "ModSync/1.0 (Android; +https://multitheftauto.com)")
            .header("Accept", "text/html,application/xhtml+xml")
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("A lista pública respondeu HTTP ${response.code}.")
            }
            val html = response.body?.string().orEmpty()
            val servers = parse(html)
            if (servers.isEmpty()) {
                throw IOException("Nenhum servidor encontrado na lista pública.")
            }
            servers
        }
    }

    fun parse(html: String): List<MtaServer> {
        val fromJsonLd = parseJsonLd(html)
        if (fromJsonLd.isNotEmpty()) return fromJsonLd
        return parseFallback(html)
    }

    private fun parseJsonLd(html: String): List<MtaServer> {
        val blockRegex = Regex(
            "<script[^>]*type=[\"']application/ld\\+json[\"'][^>]*>(.*?)</script>",
            RegexOption.DOT_MATCHES_ALL,
        )
        val servers = mutableListOf<MtaServer>()
        blockRegex.findAll(html).forEach { match ->
            val json = match.groupValues[1].trim()
            val root = runCatching { JSONObject(json) }.getOrNull() ?: return@forEach
            val items: JSONArray = root.optJSONArray("itemListElement") ?: return@forEach
            for (i in 0 until items.length()) {
                val item = items.optJSONObject(i)?.optJSONObject("item") ?: continue
                val address = item.optString("url")
                val parsed = MtaProtocol.parseAddress(address) ?: continue
                val players = item.optInt("playersOnline", -1).takeIf { it >= 0 }
                servers += MtaServer(
                    name = decodeEntities(item.optString("name")).ifBlank { "Servidor ${parsed.first}" },
                    host = parsed.first,
                    port = parsed.second,
                    players = players,
                )
            }
        }
        return servers.distinctBy { it.address }
    }

    private fun parseFallback(html: String): List<MtaServer> {
        val regex = Regex("\\b(\\d{1,3}(?:\\.\\d{1,3}){3}):(\\d{2,5})\\b")
        return regex.findAll(html)
            .mapNotNull { match ->
                val host = match.groupValues[1]
                val port = match.groupValues[2].toIntOrNull() ?: return@mapNotNull null
                if (port !in 1..65535) return@mapNotNull null
                MtaServer(name = "Servidor $host", host = host, port = port)
            }
            .distinctBy { it.address }
            .toList()
    }

    private fun decodeEntities(value: String): String = value
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#039;", "'")
        .replace("&#39;", "'")

    companion object {
        const val DEFAULT_URL = "https://community.multitheftauto.com/index.php?p=servers"
    }
}
