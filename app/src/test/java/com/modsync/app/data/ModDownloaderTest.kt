package com.modsync.app.data

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

class ModDownloaderTest {

    private lateinit var server: MockWebServer
    private lateinit var directory: File
    private val payload = ByteArray(120_000) { (it % 251).toByte() }
    private var sawRangeRequest = false

    @Before
    fun setUp() {
        directory = Files.createTempDirectory("mods").toFile()
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val range = request.getHeader("Range")
                val start = if (range != null) {
                    sawRangeRequest = true
                    range.removePrefix("bytes=").substringBefore('-').toIntOrNull() ?: 0
                } else {
                    0
                }
                val body = payload.copyOfRange(start, payload.size)
                return MockResponse()
                    .setResponseCode(if (start > 0) 206 else 200)
                    .setHeader("Accept-Ranges", "bytes")
                    .setHeader("Content-Type", "application/java-archive")
                    .apply {
                        if (start > 0) {
                            setHeader("Content-Range", "bytes $start-${payload.size - 1}/${payload.size}")
                        }
                    }
                    .setBody(Buffer().write(body))
            }
        }
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun url() = server.url("/mods/a.jar").toString()

    @Test
    fun `baixa arquivo e reporta progresso`() = runBlocking {
        val progress = mutableListOf<DownloadProgress>()
        val downloader = ModDownloader(OkHttpClient(), directory)

        val result = downloader.download(
            listOf(ModFile(name = "a.jar", url = url(), sizeBytes = payload.size.toLong()))
        ) { progress += it }

        val file = result.files.single()
        assertEquals("a.jar", file.name)
        assertEquals(payload.size.toLong(), file.length())
        assertTrue(payload.contentEquals(file.readBytes()))
        assertTrue(progress.isNotEmpty())
        assertEquals(payload.size.toLong(), progress.last().overallBytes)
        assertEquals(payload.size.toLong(), progress.last().overallTotal)
    }

    @Test
    fun `retoma download a partir do arquivo parcial`() = runBlocking {
        File(directory, "a.jar.part").writeBytes(payload.copyOfRange(0, 50_000))

        val downloader = ModDownloader(OkHttpClient(), directory)
        val result = downloader.download(
            listOf(ModFile(name = "a.jar", url = url(), sizeBytes = payload.size.toLong()))
        ) {}

        assertTrue("Deveria enviar Range", sawRangeRequest)
        assertEquals(payload.size.toLong(), result.files.single().length())
        assertTrue(payload.contentEquals(result.files.single().readBytes()))
    }

    @Test
    fun `pula arquivo ja completo`() = runBlocking {
        File(directory, "a.jar").writeBytes(payload)

        val downloader = ModDownloader(OkHttpClient(), directory)
        val result = downloader.download(
            listOf(ModFile(name = "a.jar", url = url(), sizeBytes = payload.size.toLong()))
        ) {}

        assertTrue(result.files.isEmpty())
        assertEquals(1, result.skipped.size)
    }

    @Test
    fun `usa fileName e aceita checksum valido`() = runBlocking {
        val sha1 = MessageDigest.getInstance("SHA-1").digest(payload)
            .joinToString("") { "%02x".format(it) }
        val downloader = ModDownloader(OkHttpClient(), directory)

        val result = downloader.download(
            listOf(ModFile(name = "Pacote de skins", fileName = "skins.zip", url = url(), sha1 = sha1))
        ) {}

        assertEquals("skins.zip", result.files.single().name)
        assertTrue(payload.contentEquals(result.files.single().readBytes()))
    }

    @Test
    fun `descarta arquivo quando checksum nao confere`() = runBlocking {
        val downloader = ModDownloader(OkHttpClient(), directory)
        try {
            downloader.download(
                listOf(ModFile(name = "a.jar", url = url(), sha1 = "0".repeat(40)))
            ) {}
            throw AssertionError("Deveria rejeitar checksum incorreto")
        } catch (error: java.io.IOException) {
            assertTrue(error.message!!.contains("SHA-1"))
            assertTrue(!File(directory, "a.jar").exists())
            assertTrue(!File(directory, "a.jar.part").exists())
        }
    }
}
