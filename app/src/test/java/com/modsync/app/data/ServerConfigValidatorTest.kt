package com.modsync.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ServerConfigValidatorTest {

    @Test
    fun `aceita IPv4 e hostnames`() {
        assertNull(ServerConfigValidator.validateHost("192.168.0.10"))
        assertNull(ServerConfigValidator.validateHost("10.0.0.2"))
        assertNull(ServerConfigValidator.validateHost("mc.meuservidor.com"))
        assertNull(ServerConfigValidator.validateHost(" 192.168.1.50 "))
    }

    @Test
    fun `recusa host vazio ou com esquema`() {
        assertNotNull(ServerConfigValidator.validateHost(""))
        assertNotNull(ServerConfigValidator.validateHost("http://192.168.0.10"))
        assertNotNull(ServerConfigValidator.validateHost("192.168.0.10:8080"))
        assertNotNull(ServerConfigValidator.validateHost("host com espaço"))
    }

    @Test
    fun `valida faixa de portas`() {
        assertNull(ServerConfigValidator.validatePort("22003"))
        assertNull(ServerConfigValidator.validatePort("1"))
        assertNull(ServerConfigValidator.validatePort("65535"))
        assertNotNull(ServerConfigValidator.validatePort("0"))
        assertNotNull(ServerConfigValidator.validatePort("65536"))
        assertNotNull(ServerConfigValidator.validatePort("abc"))
        assertNotNull(ServerConfigValidator.validatePort(""))
    }

    @Test
    fun `monta URLs do MTA e do manifesto`() {
        val config = ServerConfig("192.168.0.10", 22003)

        assertEquals("http://192.168.0.10:22003", config.baseUrl)
        assertEquals(22005, config.httpPort)
        assertEquals("http://192.168.0.10:22005/mods/manifest.json", config.manifestUrl)
        assertEquals(
            listOf(
                "http://192.168.0.10:22005/mods/manifest.json",
                "http://192.168.0.10:22003/mods/manifest.json",
            ),
            config.manifestUrls(),
        )
        assertEquals("http://192.168.0.10:22005/mods/a.jar", config.resolve("a.jar"))
        assertEquals("http://192.168.0.10:22005/files/a.jar", config.resolve("/files/a.jar"))
        assertEquals("https://cdn.x/a.jar", config.resolve("https://cdn.x/a.jar"))
    }
}
