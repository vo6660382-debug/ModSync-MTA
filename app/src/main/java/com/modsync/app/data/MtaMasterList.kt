package com.modsync.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.io.IOException
import java.util.concurrent.TimeUnit

/** De onde veio a lista mestra carregada. */
enum class MasterListSource(val label: String) {
    ASE("Lista mestra ASE · master.multitheftauto.com"),
    JSON("Lista mestra JSON · mtasa.com/api"),
}

data class MasterListResult(
    val servers: List<MtaServer>,
    val source: MasterListSource,
)

/**
 * Lista mestra oficial do MTA:SA.
 *
 * O protocolo usado pelo próprio cliente é o ASE ("All Seeing Eye"), servido em
 * `https://master.multitheftauto.com/ase/mta/` (formato binário versão 2).
 * Se ele falhar, o app cai para a lista JSON oficial em `https://mtasa.com/api/`.
 */
class MtaMasterList(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build(),
) {

    suspend fun fetch(): MasterListResult = withContext(Dispatchers.IO) {
        val errors = mutableListOf<String>()

        // 1) Protocolo ASE (o mesmo que o cliente MTA usa)
        try {
            val data = download(ASE_URL, "application/octet-stream")
            val servers = AseMasterListParser.parse(data)
            if (servers.isNotEmpty()) {
                return@withContext MasterListResult(sortByPlayers(servers), MasterListSource.ASE)
            }
            errors += "ASE: lista vazia"
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            errors += "ASE: ${e.message}"
        }

        // 2) Lista JSON oficial (mesma origem de dados)
        try {
            val raw = String(download(JSON_URL, "application/json"), Charsets.UTF_8)
            val servers = parseJson(raw)
            if (servers.isNotEmpty()) {
                return@withContext MasterListResult(sortByPlayers(servers), MasterListSource.JSON)
            }
            errors += "JSON: lista vazia"
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            errors += "JSON: ${e.message}"
        }

        throw IOException("Não foi possível carregar a lista mestra do MTA (${errors.joinToString("; ")}).")
    }

    private fun download(url: String, accept: String): ByteArray {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "ModSync/1.0 (Android; +https://multitheftauto.com)")
            .header("Accept", accept)
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code} em $url")
            }
            return response.body?.bytes() ?: throw IOException("Resposta vazia de $url")
        }
    }

    private fun sortByPlayers(servers: List<MtaServer>): List<MtaServer> =
        servers.sortedWith(compareByDescending<MtaServer> { it.players ?: -1 }.thenBy { it.name.lowercase() })

    /** Lê a lista JSON oficial: `[{ "ip": "...", "port": 22003, ... }]`. */
    fun parseJson(raw: String): List<MtaServer> {
        val array = try {
            JSONArray(raw.trim())
        } catch (e: Exception) {
            throw IOException("Lista mestra JSON inválida: ${e.message}")
        }

        val servers = ArrayList<MtaServer>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val host = item.optString("ip").trim()
            val port = item.optInt("port", -1)
            if (host.isEmpty() || port !in 1..65535) continue
            servers += MtaServer(
                name = item.optString("name").ifBlank { "Servidor $host" },
                host = host,
                port = port,
                players = item.optInt("players", -1).takeIf { it >= 0 },
                maxPlayers = item.optInt("maxplayers", -1).takeIf { it > 0 },
                version = item.optString("version").ifBlank { null },
                passworded = item.optInt("password", 0) == 1,
            )
        }
        return servers
    }

    companion object {
        const val ASE_URL = "https://master.multitheftauto.com/ase/mta/"
        const val JSON_URL = "https://mtasa.com/api/"
    }
}

/**
 * Parser da lista mestra ASE versão 2 (formato binário big-endian).
 *
 * Cabeçalho: u16 count (0) + u16 versão (2) + u32 flags + u32 sequência + u32 total.
 * Cada servidor: u16 tamanho do bloco, IP (4 bytes), porta do jogo (u16) e os
 * campos indicados pelas flags, sempre com comprimento de string em 1 byte.
 * O arquivo termina com o marcador 0x12345679.
 */
object AseMasterListParser {

    private const val EOF_MARKER = 0x12345679

    private const val ASE_HAS_PLAYER_COUNT = 0x0004
    private const val ASE_HAS_MAX_PLAYER_COUNT = 0x0008
    private const val ASE_HAS_GAME_NAME = 0x0010
    private const val ASE_HAS_SERVER_NAME = 0x0020
    private const val ASE_HAS_GAME_MODE = 0x0040
    private const val ASE_HAS_MAP_NAME = 0x0080
    private const val ASE_HAS_SERVER_VERSION = 0x0100
    private const val ASE_HAS_PASSWORDED_FLAG = 0x0200
    private const val ASE_HAS_SERIALS_FLAG = 0x0400
    private const val ASE_HAS_PLAYER_LIST = 0x0800
    private const val ASE_HAS_RESPONDING_FLAG = 0x1000
    private const val ASE_HAS_RESTRICTION_FLAGS = 0x2000
    private const val ASE_HAS_SEARCH_IGNORE_SECTIONS = 0x4000
    private const val ASE_HAS_KEEP_FLAG = 0x8000
    private const val ASE_HAS_HTTP_PORT = 0x080000
    private const val ASE_HAS_SPECIAL_FLAGS = 0x100000

    fun parse(data: ByteArray): List<MtaServer> {
        if (data.size < 20) throw IOException("Lista mestra ASE vazia ou truncada.")

        val eof = ((data[data.size - 4].toInt() and 0xFF) shl 24) or
            ((data[data.size - 3].toInt() and 0xFF) shl 16) or
            ((data[data.size - 2].toInt() and 0xFF) shl 8) or
            (data[data.size - 1].toInt() and 0xFF)
        if (eof != EOF_MARKER) {
            throw IOException("Lista mestra ASE sem marcador de fim (0x12345679).")
        }

        val reader = ByteReader(data)
        var count = reader.u16()
        var version = 0
        if (count == 0) version = reader.u16()
        if (version != 2) throw IOException("Versão de lista mestra ASE não suportada: $version")

        val flags = reader.u32().toInt()
        reader.u32() // número de sequência
        val serverCount = reader.u32()

        val hasPlayers = flags and ASE_HAS_PLAYER_COUNT != 0
        val hasMaxPlayers = flags and ASE_HAS_MAX_PLAYER_COUNT != 0
        val hasGameName = flags and ASE_HAS_GAME_NAME != 0
        val hasName = flags and ASE_HAS_SERVER_NAME != 0
        val hasGameMode = flags and ASE_HAS_GAME_MODE != 0
        val hasMap = flags and ASE_HAS_MAP_NAME != 0
        val hasVersion = flags and ASE_HAS_SERVER_VERSION != 0
        val hasPassworded = flags and ASE_HAS_PASSWORDED_FLAG != 0
        val hasSerials = flags and ASE_HAS_SERIALS_FLAG != 0
        val hasPlayerList = flags and ASE_HAS_PLAYER_LIST != 0
        val hasResponding = flags and ASE_HAS_RESPONDING_FLAG != 0
        val hasRestrictions = flags and ASE_HAS_RESTRICTION_FLAGS != 0
        val hasSearchIgnore = flags and ASE_HAS_SEARCH_IGNORE_SECTIONS != 0
        val hasKeep = flags and ASE_HAS_KEEP_FLAG != 0
        val hasHttpPort = flags and ASE_HAS_HTTP_PORT != 0
        val hasSpecial = flags and ASE_HAS_SPECIAL_FLAGS != 0

        val servers = ArrayList<MtaServer>(serverCount.coerceAtMost(MAX_SERVERS).toInt())

        var parsed = 0L
        while (parsed < serverCount && reader.remaining() >= 6) {
            parsed++
            val length = reader.u16()
            if (length < 6) throw IOException("Bloco inválido na lista mestra ASE.")
            val blockEnd = reader.position + length - 2

            val ipBytes = reader.bytes(4)
            val host = "${ipBytes[3].toInt() and 0xFF}.${ipBytes[2].toInt() and 0xFF}." +
                "${ipBytes[1].toInt() and 0xFF}.${ipBytes[0].toInt() and 0xFF}"
            val port = reader.u16()

            val players = if (hasPlayers) reader.u16() else null
            val maxPlayers = if (hasMaxPlayers) reader.u16() else null
            if (hasGameName) reader.string()
            val name = if (hasName) reader.string() else null
            if (hasGameMode) reader.string()
            if (hasMap) reader.string()
            val versionText = if (hasVersion) reader.string() else null
            val passworded = hasPassworded && reader.u8() == 1
            if (hasSerials) reader.u8()

            if (hasPlayerList) {
                val playerCount = reader.u16()
                repeat(playerCount) { reader.string() }
            }
            if (hasResponding) reader.u8()
            if (hasRestrictions) reader.u32()
            if (hasSearchIgnore) {
                val sections = reader.u8()
                repeat(sections) {
                    reader.u8() // offset
                    reader.u8() // tamanho
                }
            }
            if (hasKeep) reader.u8()
            if (hasHttpPort) reader.u16()
            if (hasSpecial) reader.u8()

            if (port in 1..65535) {
                servers += MtaServer(
                    name = name?.ifBlank { null } ?: "Servidor $host",
                    host = host,
                    port = port,
                    players = players,
                    maxPlayers = maxPlayers?.takeIf { it > 0 },
                    version = versionText?.ifBlank { null },
                    passworded = passworded,
                )
            }

            // Avança para o fim do bloco, mesmo que o formato traga campos extras.
            if (blockEnd in reader.position..data.size) {
                reader.seek(blockEnd)
            }
        }

        if (servers.isEmpty()) throw IOException("Lista mestra ASE não retornou servidores.")
        return servers
    }

    private const val MAX_SERVERS = 20_000L

    private class ByteReader(private val data: ByteArray) {
        var position: Int = 0
            private set

        fun remaining(): Int = data.size - position

        fun seek(newPosition: Int) {
            position = newPosition
        }

        fun u8(): Int {
            requireAvailable(1)
            return data[position++].toInt() and 0xFF
        }

        fun u16(): Int {
            requireAvailable(2)
            val value = ((data[position].toInt() and 0xFF) shl 8) or (data[position + 1].toInt() and 0xFF)
            position += 2
            return value
        }

        fun u32(): Long {
            requireAvailable(4)
            var value = 0L
            for (i in 0 until 4) {
                value = (value shl 8) or (data[position + i].toLong() and 0xFF)
            }
            position += 4
            return value
        }

        fun bytes(length: Int): ByteArray {
            requireAvailable(length)
            val result = data.copyOfRange(position, position + length)
            position += length
            return result
        }

        fun string(): String {
            val length = u8()
            return String(bytes(length), Charsets.UTF_8)
        }

        private fun requireAvailable(count: Int) {
            if (remaining() < count) throw IOException("Lista mestra ASE truncada.")
        }
    }
}
