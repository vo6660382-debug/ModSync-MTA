package com.modsync.app.data

import android.content.Context

/**
 * Endereço de um servidor MTA.
 *
 * `port` é a porta do jogo (padrão 22003, usada em `mtasa://ip:porta`).
 * O manifesto de mods é buscado no servidor HTTP de recursos (porta + 2,
 * padrão 22005) e, como alternativa, na própria porta informada.
 */
data class ServerConfig(val host: String, val port: Int) {

    /** Ex.: http://192.168.0.10:22003 */
    val baseUrl: String get() = "http://$host:$port"

    /** Porta do servidor HTTP de recursos (padrão 22005). */
    val httpPort: Int get() = MtaProtocol.httpPort(port)

    /** Ex.: http://192.168.0.10:22005 */
    val resourceBaseUrl: String get() = "http://$host:$httpPort"

    val manifestUrl: String get() = "$resourceBaseUrl/mods/manifest.json"

    /** Candidatos de manifesto, na ordem de tentativa. */
    fun manifestUrls(): List<String> = listOf(
        "$resourceBaseUrl/mods/manifest.json",
        "$baseUrl/mods/manifest.json",
    ).distinct()

    fun resolve(path: String, base: String = resourceBaseUrl): String = when {
        path.startsWith("http://") || path.startsWith("https://") -> path
        path.startsWith("/") -> base + path
        else -> "$base/mods/$path"
    }
}

object ServerConfigValidator {

    // IPv4, IPv6 simples ou hostname (ex.: 192.168.0.10, mc.meuservidor.com)
    private val HOST_PATTERN = Regex(
        "^(?=.{1,253}$)([a-zA-Z0-9]([a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?\\.)*" +
            "[a-zA-Z0-9]([a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?$"
    )

    /** Retorna a mensagem de erro, ou `null` quando o host é válido. */
    fun validateHost(raw: String): String? {
        val host = raw.trim()
        return when {
            host.isEmpty() -> "Informe o IP ou o host do servidor."
            host.contains("://") -> "Digite apenas o IP/host, sem http:// ou https://."
            host.contains('/') -> "O host não pode conter barras."
            host.contains(' ') -> "O host não pode conter espaços."
            !HOST_PATTERN.matches(host) -> "IP ou host inválido. Exemplo: 192.168.0.10"
            else -> null
        }
    }

    /** Retorna a mensagem de erro, ou `null` quando a porta é válida. */
    fun validatePort(raw: String): String? {
        val port = raw.trim()
        if (port.isEmpty()) return "Informe a porta."
        val value = port.toIntOrNull() ?: return "A porta deve ser um número."
        return if (value in 1..65535) null else "A porta deve estar entre 1 e 65535."
    }
}

/** Persiste o último servidor usado, para não digitar tudo de novo. */
class ServerSettingsStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): ServerConfig? {
        val host = prefs.getString(KEY_HOST, null) ?: return null
        val port = prefs.getInt(KEY_PORT, DEFAULT_PORT)
        return ServerConfig(host, port)
    }

    fun save(config: ServerConfig) {
        prefs.edit()
            .putString(KEY_HOST, config.host)
            .putInt(KEY_PORT, config.port)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "modsync_settings"
        private const val KEY_HOST = "host"
        private const val KEY_PORT = "port"
        const val DEFAULT_PORT = MtaProtocol.DEFAULT_GAME_PORT
    }
}
