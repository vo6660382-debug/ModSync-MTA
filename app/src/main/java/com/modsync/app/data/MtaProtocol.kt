package com.modsync.app.data

/**
 * Constantes e formatos do MTA:SA (Multi Theft Auto).
 *
 * Um servidor MTA usa três portas, derivadas da porta principal (padrão 22003):
 *  - jogo:   porta principal (UDP)
 *  - HTTP:   porta + 2  (TCP, web de recursos)
 *  - ASE:    porta + 123 (UDP, consulta do servidor)
 *
 * O cliente é aberto pela URI `mtasa://ip:porta`.
 */
object MtaProtocol {

    const val URI_SCHEME = "mtasa"

    const val DEFAULT_GAME_PORT = 22003
    const val HTTP_PORT_OFFSET = 2
    const val ASE_PORT_OFFSET = 123

    fun connectUri(host: String, port: Int): String = "$URI_SCHEME://$host:$port"

    fun httpPort(gamePort: Int): Int = gamePort + HTTP_PORT_OFFSET

    fun asePort(gamePort: Int): Int = gamePort + ASE_PORT_OFFSET

    /**
     * Aceita "ip:porta", "mtasa://ip:porta" ou só "ip".
     * Retorna `null` quando não é possível interpretar.
     */
    fun parseAddress(raw: String): Pair<String, Int>? {
        var value = raw.trim()
        if (value.startsWith("$URI_SCHEME://")) value = value.removePrefix("$URI_SCHEME://")
        value = value.trimEnd('/')
        val host = value.substringBefore(':')
        val portPart = value.substringAfter(':', "")
        if (host.isEmpty()) return null
        val port = portPart.toIntOrNull() ?: if (portPart.isEmpty()) DEFAULT_GAME_PORT else return null
        if (port !in 1..65535) return null
        return host to port
    }
}
