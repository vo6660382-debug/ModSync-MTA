package com.modsync.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.modsync.app.data.ManifestException
import com.modsync.app.data.ManifestParser
import com.modsync.app.data.ModDownloader
import com.modsync.app.data.ModManifest
import com.modsync.app.data.MtaProtocol
import com.modsync.app.data.MtaQuery
import com.modsync.app.data.MtaServer
import com.modsync.app.data.MtaServerDetails
import com.modsync.app.data.MtaMasterList
import com.modsync.app.data.ServerConfig
import com.modsync.app.data.ServerConfigValidator
import com.modsync.app.data.ServerSettingsStore
import com.modsync.app.data.formatBytes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val settingsStore = ServerSettingsStore(application)

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    /** Pasta de destino: Android/data/com.modsync.app/files/mods */
    val downloadDirectory: File =
        File(application.getExternalFilesDir(null) ?: application.filesDir, "mods")

    private val downloader = ModDownloader(client, downloadDirectory)
    private val mtaQuery = MtaQuery()
    private val masterList = MtaMasterList(client)

    private val savedConfig = settingsStore.load()

    private val _state = MutableStateFlow(
        UiState(
            host = savedConfig?.host.orEmpty(),
            port = (savedConfig?.port ?: MtaProtocol.DEFAULT_GAME_PORT).toString(),
            destinationPath = downloadDirectory.absolutePath,
        )
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var downloadJob: Job? = null
    private var serverConfig: ServerConfig? = savedConfig

    // ---------------------------------------------------------------- entrada

    fun onHostChange(value: String) {
        _state.update { it.copy(host = value, hostError = null, message = null) }
    }

    fun onPortChange(value: String) {
        _state.update { it.copy(port = value.filter(Char::isDigit).take(5), portError = null, message = null) }
    }

    // ---------------------------------------------------------------- conexão

    fun connect() {
        val current = _state.value
        val hostError = ServerConfigValidator.validateHost(current.host)
        val portError = ServerConfigValidator.validatePort(current.port)
        if (hostError != null || portError != null) {
            _state.update { it.copy(hostError = hostError, portError = portError) }
            return
        }

        val config = ServerConfig(current.host.trim(), current.port.trim().toInt())
        serverConfig = config
        settingsStore.save(config)

        viewModelScope.launch {
            _state.update {
                it.copy(
                    phase = Phase.CONNECTING,
                    details = null,
                    manifest = null,
                    selected = emptySet(),
                    download = null,
                    message = null,
                )
            }

            val (detailsResult, manifestResult) = coroutineScope {
                val details = async { runCatching { mtaQuery.query(config.host, config.port) } }
                val manifest = async { runCatching { fetchManifest(config) } }
                details.await() to manifest.await()
            }

            val details = detailsResult.getOrNull()
            val manifest = manifestResult.getOrNull()

            val summary = buildString {
                if (details != null) {
                    append(details.name)
                    if (details.players != null) append(" • ${details.playersLabel} jogadores")
                }
                if (manifest != null) {
                    if (isNotEmpty()) append(" • ")
                    append("${manifest.mods.size} mod(s)")
                }
            }

            when {
                details != null && manifest != null -> _state.update {
                    it.copy(
                        phase = Phase.READY,
                        details = details,
                        manifest = manifest,
                        selected = manifest.mods.map { mod -> mod.url }.toSet(),
                        message = "Conectado: $summary",
                    )
                }

                details != null -> _state.update {
                    it.copy(
                        phase = Phase.READY,
                        details = details,
                        message = "Conectado: $summary. O servidor não publicou /mods/manifest.json — o download de mods fica indisponível.",
                    )
                }

                manifest != null -> _state.update {
                    it.copy(
                        phase = Phase.READY,
                        manifest = manifest,
                        selected = manifest.mods.map { mod -> mod.url }.toSet(),
                        message = "Manifesto carregado, mas o servidor não respondeu à consulta ASE " +
                            "(UDP ${MtaProtocol.asePort(config.port)}).",
                    )
                }

                else -> _state.update {
                    it.copy(
                        phase = Phase.ERROR,
                        message = "Não foi possível falar com ${config.host}:${config.port}. " +
                            (detailsResult.exceptionOrNull()?.let { e -> friendlyMessage(e, config) }
                                ?: "Verifique o endereço e a rede."),
                    )
                }
            }
        }
    }

    private suspend fun fetchManifest(config: ServerConfig): ModManifest = withContext(Dispatchers.IO) {
        var lastError: Exception? = null

        // 1º: porta HTTP de recursos (jogo + 2, padrão 22005); 2º: porta informada.
        for (manifestUrl in config.manifestUrls()) {
            val base = manifestUrl.removeSuffix("/mods/manifest.json")
            try {
                val request = Request.Builder()
                    .url(manifestUrl)
                    .header("Accept", "application/json, text/plain;q=0.9, */*;q=0.8")
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("HTTP ${response.code} em $manifestUrl")
                    }
                    val body = response.body?.string().orEmpty()
                    return@withContext ManifestParser.parse(body, base)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }
        }

        throw lastError ?: IOException(
            "Manifesto não encontrado. Publique /mods/manifest.json em ${config.resourceBaseUrl}."
        )
    }

    // ------------------------------------------------- lista de servidores

    fun openBrowser() {
        val existing = _state.value.browser
        _state.update { it.copy(browser = existing ?: BrowserState(loading = true)) }
        if (existing?.servers.isNullOrEmpty() && existing?.loading != true) refreshServers()
    }

    fun closeBrowser() {
        _state.update { it.copy(browser = null) }
    }

    fun onBrowserQueryChange(value: String) {
        _state.update { s -> s.copy(browser = (s.browser ?: BrowserState()).copy(query = value)) }
    }

    fun refreshServers() {
        if (_state.value.browser?.loading == true) return
        _state.update { s -> s.copy(browser = (s.browser ?: BrowserState()).copy(loading = true, error = null)) }

        viewModelScope.launch {
            try {
                val result = masterList.fetch()
                _state.update { s ->
                    s.copy(
                        browser = (s.browser ?: BrowserState()).copy(
                            loading = false,
                            servers = result.servers,
                            source = result.source.label,
                            error = null,
                            loadedAt = System.currentTimeMillis(),
                        )
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { s ->
                    s.copy(
                        browser = (s.browser ?: BrowserState()).copy(
                            loading = false,
                            error = e.message ?: "Falha ao carregar a lista pública de servidores.",
                        )
                    )
                }
            }
        }
    }

    fun selectServer(server: MtaServer) {
        _state.update {
            it.copy(
                host = server.host,
                port = server.port.toString(),
                hostError = null,
                portError = null,
                browser = null,
            )
        }
        connect()
    }

    // ------------------------------------------------------------ seleção

    fun toggleSelection(url: String) {
        _state.update { s ->
            s.copy(selected = if (url in s.selected) s.selected - url else s.selected + url)
        }
    }

    fun selectAll() {
        val manifest = _state.value.manifest ?: return
        _state.update { it.copy(selected = manifest.mods.map { mod -> mod.url }.toSet()) }
    }

    fun clearSelection() {
        _state.update { it.copy(selected = emptySet()) }
    }

    // ------------------------------------------------------------ download

    fun downloadSelected() {
        val current = _state.value
        val manifest = current.manifest ?: return
        val selected = manifest.mods.filter { it.url in current.selected }
        if (selected.isEmpty()) {
            _state.update { it.copy(message = "Selecione pelo menos um mod.") }
            return
        }
        if (downloadJob?.isActive == true) return

        downloadJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    phase = Phase.DOWNLOADING,
                    download = DownloadState(totalFiles = selected.size),
                    message = null,
                )
            }
            try {
                val result = downloader.download(selected) { progress ->
                    _state.update {
                        it.copy(
                            download = DownloadState(
                                index = progress.index + 1,
                                totalFiles = progress.totalFiles,
                                currentFile = progress.currentFile,
                                fileBytes = progress.fileBytes,
                                fileTotal = progress.fileTotal,
                                overallBytes = progress.overallBytes,
                                overallTotal = progress.overallTotal,
                                speedBytesPerSecond = progress.speedBytesPerSecond,
                                etaSeconds = progress.etaSeconds,
                            )
                        )
                    }
                }
                val message = buildString {
                    append("${result.files.size} mod(s) baixado(s)")
                    if (result.skipped.isNotEmpty()) {
                        append(" • ${result.skipped.size} já estava(m) atualizado(s)")
                    }
                    append(" • ${formatBytes(result.totalBytes)} em ")
                    append("${(result.durationMs / 1000).coerceAtLeast(1)}s")
                }
                _state.update { it.copy(phase = Phase.FINISHED, download = null, message = message) }
            } catch (e: CancellationException) {
                _state.update {
                    it.copy(
                        phase = Phase.READY,
                        download = null,
                        message = "Download cancelado. Os arquivos parciais ficam salvos para retomar depois.",
                    )
                }
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        phase = Phase.ERROR,
                        download = null,
                        message = "Falha no download: ${friendlyMessage(e, serverConfig)}",
                    )
                }
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
    }

    fun consumeMessage() {
        _state.update { it.copy(message = null) }
    }

    fun showMessage(text: String) {
        _state.update { it.copy(message = text) }
    }

    // ------------------------------------------------------------- helpers

    private fun friendlyMessage(error: Throwable, config: ServerConfig?): String = when (error) {
        is ManifestException -> error.message ?: "Manifesto inválido."
        is UnknownHostException ->
            "Host não encontrado: ${config?.host ?: "?"}. Confira o IP e a conexão."
        is ConnectException ->
            "Conexão recusada em ${config?.host ?: "?"}. O servidor está online?"
        is SocketTimeoutException ->
            "Tempo esgotado ao falar com ${config?.host ?: "?"}. Verifique o firewall."
        is IOException -> error.message ?: "Erro de rede."
        else -> error.message ?: "Erro inesperado."
    }
}
