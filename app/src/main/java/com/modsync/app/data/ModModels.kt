package com.modsync.app.data

import java.util.Locale

/** Um arquivo (.jar, .zip, config...) anunciado no manifesto do servidor. */
data class ModFile(
    /** Nome amigável mostrado na lista; pode ser diferente do nome do arquivo. */
    val name: String,
    val url: String,
    val sizeBytes: Long = -1L,
    val sha1: String? = null,
    /** Nome seguro gravado no disco. Por padrão preserva a compatibilidade com manifests antigos. */
    val fileName: String = name,
) {
    val sizeLabel: String
        get() = if (sizeBytes > 0) formatBytes(sizeBytes) else "tamanho desconhecido"
}

/** Conteúdo do `manifest.json` servido pelo servidor. */
data class ModManifest(
    val serverName: String,
    val version: String?,
    val mods: List<ModFile>,
)

/** Erro de formato/conteúdo do manifesto, com mensagem pronta para o usuário. */
class ManifestException(message: String) : Exception(message)

fun formatBytes(bytes: Long): String {
    if (bytes < 0) return "—"
    if (bytes < 1024) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble() / 1024.0
    var unit = 0
    while (value >= 1024.0 && unit < units.lastIndex) {
        value /= 1024.0
        unit++
    }
    return String.format(Locale.US, "%.1f %s", value, units[unit])
}

fun formatEta(seconds: Long): String = when {
    seconds <= 0L -> "calculando…"
    seconds < 60L -> "${seconds}s"
    else -> String.format(Locale.US, "%dmin %02ds", seconds / 60, seconds % 60)
}
