package com.modsync.app.data

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.net.URL
import java.net.URLDecoder

/**
 * Lê o manifesto do servidor.
 *
 * Formatos aceitos:
 *
 * 1) JSON (recomendado):
 * ```json
 * {
 *   "server": "Meu Servidor",
 *   "version": "1.20.1",
 *   "mods": [
 *     { "name": "jei", "file": "jei-1.20.1.jar", "size": 1234567, "sha1": "..." },
 *     { "name": "create", "url": "/mods/create.jar" }
 *   ]
 * }
 * ```
 * 2) Texto puro, uma linha por arquivo: `nome.jar` ou `Nome|nome.jar` ou uma URL completa.
 */
object ManifestParser {

    fun parse(raw: String, baseUrl: String): ModManifest {
        val text = raw.trim().removePrefix("\uFEFF")
        if (text.isEmpty()) {
            throw ManifestException("O servidor respondeu vazio. Confira o IP, a porta e o caminho /mods/manifest.json.")
        }
        val manifest = when {
            text.startsWith("{") || text.startsWith("[") -> parseJson(text, baseUrl)
            text.startsWith("<") -> throw ManifestException(
                "O servidor respondeu com uma página HTML em vez do manifesto. " +
                    "Confira se o serviço de mods está ativo nessa porta."
            )
            else -> parsePlainText(text, baseUrl)
        }
        if (manifest.mods.isEmpty()) throw ManifestException("Nenhum mod encontrado no manifesto do servidor.")
        return manifest
    }

    private fun parseJson(text: String, baseUrl: String): ModManifest {
        val root: JSONObject
        val array: JSONArray
        try {
            if (text.startsWith("[")) {
                root = JSONObject()
                array = JSONArray(text)
            } else {
                root = JSONObject(text)
                array = root.optJSONArray("mods")
                    ?: root.optJSONArray("files")
                    ?: throw ManifestException("O manifesto não contém a lista \"mods\".")
            }
        } catch (e: JSONException) {
            throw ManifestException("Manifesto JSON inválido: ${e.message}")
        }

        val mods = (0 until array.length()).mapNotNull { index ->
            when (val item = array.opt(index)) {
                is JSONObject -> {
                    val explicitFile = item.firstString("file", "filename", "fileName")
                    val label = item.firstString("name", "title")
                    val url = item.firstString("url", "downloadUrl", "download_url", "path")
                        .ifBlank { explicitFile.ifBlank { label } }
                    if (url.isBlank()) {
                        null
                    } else {
                        val resolved = resolveUrl(url, baseUrl)
                        val urlFileName = URL(resolved).path.substringAfterLast('/').takeIf { it.isNotBlank() }
                        val rawFileName = explicitFile.ifBlank { urlFileName ?: label }
                        val safeFileName = sanitizeFileName(rawFileName)
                            ?: throw ManifestException("Nome de arquivo inválido no manifesto: \"$rawFileName\"")
                        val sha1 = item.firstString("sha1", "sha-1").lowercase().takeIf { it.isNotBlank() }
                        if (sha1 != null && !sha1.matches(Regex("[a-f0-9]{40}"))) {
                            throw ManifestException("SHA-1 inválido para $safeFileName.")
                        }
                        ModFile(
                            name = label.ifBlank { safeFileName },
                            fileName = safeFileName,
                            url = resolved,
                            sizeBytes = item.optLong("size", item.optLong("sizeBytes", item.optLong("size_bytes", -1L))),
                            sha1 = sha1,
                        )
                    }
                }
                is String -> buildMod(item, item, -1L, null, baseUrl)
                else -> null
            }
        }

        return ModManifest(
            serverName = root.firstString("server", "serverName", "name").ifBlank { "Servidor" },
            version = root.firstString("version").ifBlank { null },
            mods = mods.distinctBy { it.url },
        )
    }

    private fun JSONObject.firstString(vararg keys: String): String = keys
        .asSequence()
        .map { optString(it).trim() }
        .firstOrNull { it.isNotBlank() }
        .orEmpty()

    private fun parsePlainText(text: String, baseUrl: String): ModManifest {
        val mods = text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .mapNotNull { line ->
                val parts = line.split('|').map { it.trim() }
                // "Nome|arquivo.jar" ou só "arquivo.jar": o nome salvo vem do arquivo.
                val file = if (parts.size >= 2) parts[1] else parts[0]
                buildMod(file, file, -1L, null, baseUrl)
            }
            .toList()
        return ModManifest(serverName = "Servidor", version = null, mods = mods.distinctBy { it.url })
    }

    private fun buildMod(rawName: String, rawUrl: String, size: Long, sha1: String?, baseUrl: String): ModFile {
        val url = resolveUrl(rawUrl, baseUrl)
        val candidate = rawName.ifBlank { URL(url).path.substringAfterLast('/') }
        val name = sanitizeFileName(candidate)
            ?: throw ManifestException("Nome de arquivo inválido no manifesto: \"$rawName\"")
        return ModFile(name = name, fileName = name, url = url, sizeBytes = size, sha1 = sha1)
    }

    fun resolveUrl(raw: String, baseUrl: String): String {
        val value = raw.trim()
        if (value.isEmpty()) throw ManifestException("O manifesto contém uma URL vazia.")
        return try {
            when {
                value.startsWith("http://", true) || value.startsWith("https://", true) -> URL(value).toString()
                value.startsWith("//") -> URL(URL(baseUrl), value).toString()
                value.startsWith("/") -> URL(baseUrl).toExternalForm().trimEnd('/') + value
                else -> URL(URL(URL(baseUrl).toExternalForm().trimEnd('/') + "/mods/"), value).toString()
            }
        } catch (_: Exception) {
            throw ManifestException("URL inválida no manifesto: \"$raw\"")
        }
    }

    /**
     * Impede path traversal ("../../etc/passwd") e nomes problemáticos.
     * Retorna `null` quando o nome não é seguro.
     */
    fun sanitizeFileName(raw: String): String? {
        var name = raw.trim()
        if (name.isEmpty()) return null
        // Qualquer tentativa de subir diretórios é rejeitada por inteiro.
        if (name.contains("..")) return null
        name = name.substringBefore('?').substringBefore('#')
        name = name.substringAfterLast('/').substringAfterLast('\\')
        name = runCatching { URLDecoder.decode(name, "UTF-8") }.getOrDefault(name)
        if (name.isEmpty() || name == "." || name == "..") return null
        if (name.contains("..")) return null
        if (name.any { it.code < 32 || it in "/\\:*?\"<>|" }) return null
        if (name.length > 180) return null
        return name
    }
}
