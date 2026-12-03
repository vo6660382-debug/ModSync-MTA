package com.modsync.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException

/**
 * Consulta um servidor MTA pelo protocolo ASE (All Seeing Eye) na porta +123.
 *
 * Resposta: "EYE1" seguido de campos com prefixo de tamanho (1 byte) e UTF-8:
 * jogo, porta, nome, gamemode, mapa, versão, senha, jogadores, máximo...
 */
class MtaQuery(private val timeoutMs: Int = 3500) {

    suspend fun query(host: String, gamePort: Int): MtaServerDetails = withContext(Dispatchers.IO) {
        val address = try {
            InetAddress.getByName(host)
        } catch (e: Exception) {
            throw IOException("Host não encontrado: $host")
        }

        DatagramSocket().use { socket ->
            socket.soTimeout = timeoutMs
            val request = byteArrayOf('s'.code.toByte())
            socket.send(
                DatagramPacket(
                    request,
                    request.size,
                    address,
                    MtaProtocol.asePort(gamePort),
                )
            )
            val buffer = ByteArray(MAX_PACKET)
            val response = DatagramPacket(buffer, buffer.size)
            try {
                socket.receive(response)
            } catch (e: SocketTimeoutException) {
                throw IOException(
                    "O servidor não respondeu na porta ASE ${MtaProtocol.asePort(gamePort)}. " +
                        "Ele pode estar offline ou com a consulta bloqueada."
                )
            }
            AseParser.parse(buffer.copyOf(response.length), host)
        }
    }

    companion object {
        private const val MAX_PACKET = 8192
    }
}

object AseParser {

    private val VERSION_REGEX = Regex("^\\d+\\.\\d+(\\.\\d+)?$")

    fun parse(data: ByteArray, host: String = ""): MtaServerDetails {
        if (data.size < 5 || String(data, 0, 4, Charsets.US_ASCII) != "EYE1") {
            throw IOException("Resposta ASE inválida do servidor.")
        }

        val fields = mutableListOf<String>()
        var index = 4
        while (index < data.size) {
            val length = data[index].toInt() and 0xFF
            index += 1
            if (length == 0) {
                fields += ""
                continue
            }
            if (index + length > data.size) break
            fields += String(data, index, length, Charsets.UTF_8)
            index += length
        }

        if (fields.size < 3) throw IOException("Resposta ASE incompleta do servidor.")

        val port = fields.getOrNull(1)?.toIntOrNull() ?: MtaProtocol.DEFAULT_GAME_PORT
        val name = fields[2].ifBlank { "Servidor MTA" }

        // O gamemode/mapa podem vir vazios; localizamos a versão (ex.: "1.6").
        var versionIndex = -1
        for (i in 3 until fields.size) {
            if (VERSION_REGEX.matches(fields[i])) {
                versionIndex = i
                break
            }
        }

        var gamemode: String? = null
        var map: String? = null
        var version: String? = null
        var passworded = false
        var players: Int? = null
        var maxPlayers: Int? = null

        if (versionIndex >= 3) {
            val meta = fields.subList(3, versionIndex).filter { it.isNotBlank() }
            gamemode = meta.getOrNull(0)
            map = meta.getOrNull(1)
            version = fields[versionIndex]
            passworded = fields.getOrNull(versionIndex + 1) == "1"
            players = fields.getOrNull(versionIndex + 2)?.toIntOrNull()
            maxPlayers = fields.getOrNull(versionIndex + 3)?.toIntOrNull()
        }

        return MtaServerDetails(
            name = name,
            gamePort = port,
            gamemode = gamemode,
            map = map,
            version = version,
            passworded = passworded,
            players = players,
            maxPlayers = maxPlayers,
        ).apply { hostForUri = host }
    }
}
