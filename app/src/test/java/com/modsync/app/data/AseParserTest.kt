package com.modsync.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class AseParserTest {

    private fun packet(vararg fields: String): ByteArray {
        val out = ArrayList<Byte>()
        "EYE1".forEach { out.add(it.code.toByte()) }
        fields.forEach { field ->
            val bytes = field.toByteArray(Charsets.UTF_8)
            out.add(bytes.size.toByte())
            bytes.forEach { out.add(it) }
        }
        return out.toByteArray()
    }

    @Test
    fun `le resposta ASE completa`() {
        val details = AseParser.parse(
            packet("mta", "22003", "Servidor Teste", "Roleplay", "Los Santos", "1.6", "0", "42", "100"),
            host = "1.2.3.4",
        )

        assertEquals("Servidor Teste", details.name)
        assertEquals(22003, details.gamePort)
        assertEquals("Roleplay", details.gamemode)
        assertEquals("Los Santos", details.map)
        assertEquals("1.6", details.version)
        assertFalse(details.passworded)
        assertEquals(42, details.players)
        assertEquals(100, details.maxPlayers)
        assertEquals("42/100", details.playersLabel)
        assertEquals("mtasa://1.2.3.4:22003", details.connectUri)
    }

    @Test
    fun `aceita servidor sem gamemode e com senha`() {
        val details = AseParser.parse(packet("mta", "22005", "Com Senha", "1.6", "1", "5", "64"))

        assertEquals("Com Senha", details.name)
        assertEquals(22005, details.gamePort)
        assertNull(details.gamemode)
        assertTrue(details.passworded)
        assertEquals(5, details.players)
        assertEquals(64, details.maxPlayers)
    }

    @Test(expected = IOException::class)
    fun `rejeita resposta invalida`() {
        AseParser.parse("NOPE".toByteArray())
    }
}
