package com.modsync.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest
import kotlin.coroutines.cancellation.CancellationException

/** Snapshot de progresso enviado para a UI a cada ~120 ms. */
data class DownloadProgress(
    val index: Int,
    val totalFiles: Int,
    val currentFile: String,
    val fileBytes: Long,
    val fileTotal: Long,
    val overallBytes: Long,
    val overallTotal: Long,
    val speedBytesPerSecond: Long,
    val etaSeconds: Long,
)

data class DownloadResult(
    val files: List<File>,
    val skipped: List<File>,
    val totalBytes: Long,
    val durationMs: Long,
)

/**
 * Baixa uma lista de mods com:
 *  - progresso por arquivo e total (via callback),
 *  - retomada de downloads interrompidos (HTTP Range + arquivo `.part`),
 *  - cancelamento imediato (a chamada HTTP é abortada),
 *  - proteção contra path traversal no nome do arquivo.
 */
class ModDownloader(
    private val client: OkHttpClient,
    private val destination: File,
) {

    suspend fun download(
        mods: List<ModFile>,
        onProgress: (DownloadProgress) -> Unit,
    ): DownloadResult = withContext(Dispatchers.IO) {
        require(mods.isNotEmpty()) { "Nenhum mod selecionado." }
        if (!destination.exists() && !destination.mkdirs()) {
            throw IOException("Não foi possível criar a pasta ${destination.absolutePath}.")
        }

        val knownTotal = mods.sumOf { if (it.sizeBytes > 0) it.sizeBytes else 0L }
        val startedAt = System.currentTimeMillis()
        var overallDone = 0L
        var lastReportAt = 0L
        var lastReportBytes = 0L
        var speed = 0L
        val saved = mutableListOf<File>()
        val skipped = mutableListOf<File>()

        fun report(force: Boolean, index: Int, file: String, fileBytes: Long, fileTotal: Long) {
            val now = System.currentTimeMillis()
            if (!force && now - lastReportAt < REPORT_INTERVAL_MS) return
            val elapsed = now - lastReportAt
            if (elapsed > 0) speed = (overallDone - lastReportBytes) * 1000L / elapsed
            lastReportAt = now
            lastReportBytes = overallDone
            val remaining = (knownTotal - overallDone).coerceAtLeast(0L)
            val eta = if (speed > 0L) remaining / speed else 0L
            onProgress(
                DownloadProgress(
                    index = index,
                    totalFiles = mods.size,
                    currentFile = file,
                    fileBytes = fileBytes,
                    fileTotal = fileTotal,
                    overallBytes = overallDone,
                    overallTotal = knownTotal,
                    speedBytesPerSecond = speed,
                    etaSeconds = eta,
                )
            )
        }

        mods.forEachIndexed { index, mod ->
            ensureActive()
            val fileName = ManifestParser.sanitizeFileName(mod.fileName)
                ?: throw IOException("Nome de arquivo inválido: ${mod.fileName}")

            val target = File(destination, fileName)
            val part = File(destination, "$fileName.part")

            // Já baixado por completo? Pula.
            val targetHasExpectedSize = mod.sizeBytes <= 0L || target.length() == mod.sizeBytes
            val targetHasExpectedHash = mod.sha1 == null || (target.exists() && sha1(target) == mod.sha1)
            if (target.exists() && targetHasExpectedSize && targetHasExpectedHash && (mod.sizeBytes > 0L || mod.sha1 != null)) {
                skipped += target
                overallDone += target.length()
                report(true, index, fileName, target.length(), target.length())
                return@forEachIndexed
            } else if (target.exists() && mod.sha1 != null && !targetHasExpectedHash) {
                target.delete()
            }

            var existing = if (part.exists()) part.length() else 0L
            val requestBuilder = Request.Builder().url(mod.url)
            if (existing > 0L) requestBuilder.header("Range", "bytes=$existing-")
            val call = client.newCall(requestBuilder.build())

            val job = currentCoroutineContext()[Job]
            val cancelHandle = job?.invokeOnCompletion { cause ->
                if (cause is CancellationException) call.cancel()
            }

            try {
                call.execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("HTTP ${response.code} ao baixar $fileName.")
                    }
                    val body = response.body ?: throw IOException("Resposta vazia do servidor para $fileName.")
                    val resumed = response.code == 206 && existing > 0L
                    if (!resumed) {
                        existing = 0L
                        part.delete()
                    }
                    overallDone += existing

                    val contentLength = body.contentLength()
                    val fileTotal = when {
                        contentLength > 0L -> existing + contentLength
                        mod.sizeBytes > 0L -> mod.sizeBytes
                        else -> -1L
                    }
                    var fileDone = existing

                    RandomAccessFile(part, "rw").use { raf ->
                        raf.setLength(existing)
                        raf.seek(existing)
                        body.byteStream().use { input ->
                            val buffer = ByteArray(BUFFER_SIZE)
                            while (true) {
                                ensureActive()
                                val read = input.read(buffer)
                                if (read == -1) break
                                raf.write(buffer, 0, read)
                                fileDone += read
                                overallDone += read
                                report(false, index, fileName, fileDone, fileTotal)
                            }
                        }
                    }

                    if (fileTotal > 0L && part.length() != fileTotal) {
                        throw IOException(
                            "Download incompleto de $fileName (${part.length()} de $fileTotal bytes). " +
                                "Tente novamente para retomar."
                        )
                    }
                    if (mod.sha1 != null && sha1(part) != mod.sha1) {
                        part.delete()
                        throw IOException("SHA-1 não confere para $fileName. O arquivo parcial foi removido; tente novamente.")
                    }
                    if (target.exists() && !target.delete()) {
                        throw IOException("Não foi possível substituir $fileName.")
                    }
                    if (!part.renameTo(target)) {
                        throw IOException("Não foi possível salvar $fileName em ${destination.absolutePath}.")
                    }
                    saved += target
                    report(true, index, fileName, fileDone, fileTotal)
                }
            } finally {
                cancelHandle?.dispose()
            }
        }

        DownloadResult(
            files = saved,
            skipped = skipped,
            totalBytes = saved.sumOf { it.length() },
            durationMs = System.currentTimeMillis() - startedAt,
        )
    }

    private fun sha1(file: File): String {
        val digest = MessageDigest.getInstance("SHA-1")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val REPORT_INTERVAL_MS = 120L
        private const val BUFFER_SIZE = 64 * 1024
    }
}
