package com.modsync.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ManifestParserTest {

    private val baseUrl = "http://192.168.0.10:8080"

    @Test
    fun `le manifesto JSON com URLs relativas e absolutas`() {
        val json = """
            {
              "server": "Meu Servidor",
              "version": "1.20.1",
              "mods": [
                { "file": "jei-1.20.1.jar", "size": 2048 },
                { "name": "create", "url": "/mods/create.jar" },
                { "url": "https://cdn.example.com/x.jar" }
              ]
            }
        """.trimIndent()

        val manifest = ManifestParser.parse(json, baseUrl)

        assertEquals("Meu Servidor", manifest.serverName)
        assertEquals("1.20.1", manifest.version)
        assertEquals(3, manifest.mods.size)
        assertEquals("$baseUrl/mods/jei-1.20.1.jar", manifest.mods[0].url)
        assertEquals(2048L, manifest.mods[0].sizeBytes)
        assertEquals("$baseUrl/mods/create.jar", manifest.mods[1].url)
        assertEquals("https://cdn.example.com/x.jar", manifest.mods[2].url)
    }

    @Test
    fun `aceita array JSON na raiz`() {
        val manifest = ManifestParser.parse("""[{"file":"a.jar"},{"file":"b.jar"}]""", baseUrl)
        assertEquals(2, manifest.mods.size)
        assertEquals("Servidor", manifest.serverName)
    }

    @Test
    fun `le lista em texto puro`() {
        val text = """
            # comentário
            jei.jar
            Create|create-0.5.jar
            https://exemplo.com/x.jar
        """.trimIndent()

        val manifest = ManifestParser.parse(text, baseUrl)

        assertEquals(3, manifest.mods.size)
        assertEquals("$baseUrl/mods/jei.jar", manifest.mods[0].url)
        assertEquals("create-0.5.jar", manifest.mods[1].name)
        assertEquals("$baseUrl/mods/create-0.5.jar", manifest.mods[1].url)
        assertEquals("https://exemplo.com/x.jar", manifest.mods[2].url)
    }

    @Test(expected = ManifestException::class)
    fun `rejeita resposta HTML`() {
        ManifestParser.parse("<!doctype html><html></html>", baseUrl)
    }

    @Test(expected = ManifestException::class)
    fun `rejeita manifesto vazio`() {
        ManifestParser.parse("   ", baseUrl)
    }

    @Test(expected = ManifestException::class)
    fun `rejeita JSON sem lista de mods`() {
        ManifestParser.parse("""{"server":"x"}""", baseUrl)
    }

    @Test
    fun `bloqueia path traversal no nome do arquivo`() {
        assertNull(ManifestParser.sanitizeFileName("../../etc/passwd"))
        assertNull(ManifestParser.sanitizeFileName(".."))
        assertNull(ManifestParser.sanitizeFileName(""))
        assertEquals("mod.jar", ManifestParser.sanitizeFileName("pasta/mod.jar"))
        assertEquals("mod.jar", ManifestParser.sanitizeFileName("mod.jar?v=2"))
    }

    @Test
    fun `rejeita nomes perigosos vindos do manifesto`() {
        val json = """{"mods":[{"file":"../../evil.jar"}]}"""
        try {
            ManifestParser.parse(json, baseUrl)
            assertTrue("Deveria lançar ManifestException", false)
        } catch (e: ManifestException) {
            assertTrue(e.message!!.contains("inválido"))
        }
    }
}
