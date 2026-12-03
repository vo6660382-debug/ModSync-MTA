package com.modsync.app.ui

import com.modsync.app.data.MtaServer
import com.modsync.app.data.MtaServerDetails
import com.modsync.app.data.ModManifest

enum class Phase { IDLE, CONNECTING, READY, DOWNLOADING, FINISHED, ERROR }

/** Progresso exibido na barra durante o download. */
data class DownloadState(
    val index: Int = 0,
    val totalFiles: Int = 0,
    val currentFile: String = "",
    val fileBytes: Long = 0L,
    val fileTotal: Long = 0L,
    val overallBytes: Long = 0L,
    val overallTotal: Long = 0L,
    val speedBytesPerSecond: Long = 0L,
    val etaSeconds: Long = 0L,
) {
    val overallFraction: Float
        get() = if (overallTotal > 0L) (overallBytes.toFloat() / overallTotal).coerceIn(0f, 1f) else 0f

    val fileFraction: Float
        get() = if (fileTotal > 0L) (fileBytes.toFloat() / fileTotal).coerceIn(0f, 1f) else 0f
}

/** Navegador de servidores públicos do MTA. */
data class BrowserState(
    val loading: Boolean = false,
    val servers: List<MtaServer> = emptyList(),
    val error: String? = null,
    val query: String = "",
    val source: String? = null,
    val loadedAt: Long? = null,
) {
    fun filtered(): List<MtaServer> {
        val term = query.trim()
        if (term.isEmpty()) return servers
        return servers.filter {
            it.name.contains(term, ignoreCase = true) || it.address.contains(term, ignoreCase = true)
        }
    }
}

data class UiState(
    val host: String = "",
    val port: String = "",
    val hostError: String? = null,
    val portError: String? = null,
    val phase: Phase = Phase.IDLE,
    val details: MtaServerDetails? = null,
    val manifest: ModManifest? = null,
    val selected: Set<String> = emptySet(),
    val download: DownloadState? = null,
    val browser: BrowserState? = null,
    val message: String? = null,
    val destinationPath: String = "",
) {
    /** Ex.: mtasa://192.168.0.10:22003 */
    val connectUri: String
        get() = "mtasa://$host:${port.ifBlank { "22003" }}"
}
