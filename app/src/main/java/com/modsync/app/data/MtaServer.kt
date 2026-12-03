package com.modsync.app.data

/** Servidor vindo da lista mestra oficial do MTA (ASE ou JSON). */
data class MtaServer(
    val name: String,
    val host: String,
    val port: Int = MtaProtocol.DEFAULT_GAME_PORT,
    val players: Int? = null,
    val maxPlayers: Int? = null,
    val version: String? = null,
    val passworded: Boolean = false,
) {
    val address: String get() = "$host:$port"

    val connectUri: String get() = MtaProtocol.connectUri(host, port)

    val playersLabel: String
        get() = when {
            players == null -> "—"
            maxPlayers != null && maxPlayers > 0 -> "$players/$maxPlayers"
            else -> players.toString()
        }
}

/** Detalhes devolvidos pela consulta ASE do servidor. */
data class MtaServerDetails(
    val name: String,
    val gamePort: Int,
    val gamemode: String? = null,
    val map: String? = null,
    val version: String? = null,
    val passworded: Boolean = false,
    val players: Int? = null,
    val maxPlayers: Int? = null,
) {
    val connectUri: String get() = MtaProtocol.connectUri(hostForUri, gamePort)

    // Preenchido pelo parser com o host consultado (a resposta ASE não traz o IP).
    var hostForUri: String = ""

    val playersLabel: String
        get() = when {
            players == null -> "—"
            maxPlayers != null && maxPlayers > 0 -> "$players/$maxPlayers"
            else -> players.toString()
        }
}
