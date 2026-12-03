package com.modsync.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException

class MtaMasterListTest {

    private val list = MtaMasterList()

    // ------------------------------------------------------------- ASE v2

    private class PacketBuilder {
        private val out = ByteArrayOutputStream()

        fun u8(value: Int) = apply { out.write(value and 0xFF) }
        fun u16(value: Int) = apply { out.write((value shr 8) and 0xFF); out.write(value and 0xFF) }
        fun u32(value: Long) = apply {
            for (shift in intArrayOf(24, 16, 8, 0)) out.write(((value shr shift) and 0xFF).toInt())
        }

        fun raw(vararg bytes: Int) = apply { bytes.forEach { out.write(it and 0xFF) } }
        fun string(value: String) = apply { val b = value.toByteArray(); u8(b.size); out.write(b) }
        fun toByteArray(): ByteArray = out.toByteArray()
    }

    private fun serverBlock(
        ip: List<Int>,
        port: Int,
        players: Int,
        maxPlayers: Int,
        name: String,
        version: String,
        passworded: Boolean,
    ): ByteArray {
        val body = PacketBuilder()
            .raw(*ip.toIntArray())
            .u16(port)
            .u16(players)
            .u16(maxPlayers)
            .string(name)
            .string(version)
            .u8(if (passworded) 1 else 0)
            .toByteArray()
        val out = ByteArrayOutputStream()
        val length = body.size + 2
        out.write((length shr 8) and 0xFF)
        out.write(length and 0xFF)
        out.write(body)
        return out.toByteArray()
    }

    private fun masterFile(
        blocks: List<ByteArray>,
        flags: Long = 0x0004L or 0x0008L or 0x0020L or 0x0100L or 0x0200L,
    ): ByteArray {
        val header = PacketBuilder()
            .u16(0)                     // contagem 0 → cabeçalho estendido
            .u16(2)                     // versão 2
            .u32(flags)                 // campos presentes em cada bloco
            .u32(700)                   // sequência
            .u32(blocks.size.toLong())  // total de servidores
            .toByteArray()

        val out = ByteArrayOutputStream()
        out.write(header)
        blocks.forEach { out.write(it) }
        out.write(byteArrayOf(0x12, 0x34, 0x56, 0x79))
        return out.toByteArray()
    }

    @Test
    fun `le lista mestra ASE versao 2`() {
        val data = masterFile(
            listOf(
                serverBlock(listOf(243, 55, 245, 198), 22003, 12, 100, "Servidor Teste", "1.7", true),
                serverBlock(listOf(1, 0, 0, 10), 22110, 0, 64, "Outro Servidor", "1.6", false),
            )
        )

        val servers = AseMasterListParser.parse(data)

        assertEquals(2, servers.size)
        assertEquals("198.245.55.243", servers[0].host)
        assertEquals(22003, servers[0].port)
        assertEquals(12, servers[0].players)
        assertEquals(100, servers[0].maxPlayers)
        assertEquals("Servidor Teste", servers[0].name)
        assertEquals("1.7", servers[0].version)
        assertTrue(servers[0].passworded)
        assertEquals("mtasa://10.0.0.1:22110", servers[1].connectUri)
        assertFalse(servers[1].passworded)
        assertEquals("0/64", servers[1].playersLabel)
    }

    @Test(expected = IOException::class)
    fun `rejeita arquivo sem marcador de fim`() {
        AseMasterListParser.parse(ByteArray(40) { 0 })
    }

    @Test(expected = IOException::class)
    fun `rejeita lista truncada`() {
        val data = masterFile(listOf(serverBlock(listOf(1, 2, 3, 4), 22003, 1, 2, "x", "1.7", false)))
        AseMasterListParser.parse(data.copyOfRange(0, 22))
    }

    @Test
    fun `pula campos extras do bloco ASE`() {
        val allFlags = 0x0004L or 0x0008L or 0x0010L or 0x0020L or 0x0040L or 0x0080L or
            0x0100L or 0x0200L or 0x0400L or 0x0800L or 0x1000L or 0x2000L or
            0x4000L or 0x8000L or 0x080000L or 0x100000L

        val body = PacketBuilder()
            .raw(9, 8, 7, 6)          // 6.7.8.9
            .u16(22003)
            .u16(5).u16(50)           // jogadores / máximo
            .string("mta")            // game name
            .string("Cheio de Flags") // nome
            .string("Roleplay")       // gamemode
            .string("Los Santos")     // mapa
            .string("1.7")            // versão
            .u8(0)                    // senha
            .u8(0)                    // serials
            .u16(2).string("a").string("b") // lista de jogadores
            .u8(0)                    // responding
            .u32(0xFFFFFFFFL)         // restriction flags
            .u8(1).u8(2).u8(3)        // search ignore: 1 seção
            .u8(1)                    // keep
            .u16(22005)               // http port
            .u8(0)                    // special flags
            .toByteArray()

        val block = ByteArrayOutputStream().apply {
            val length = body.size + 2
            write((length shr 8) and 0xFF)
            write(length and 0xFF)
            write(body)
        }.toByteArray()

        val servers = AseMasterListParser.parse(masterFile(listOf(block), flags = allFlags))

        assertEquals(1, servers.size)
        assertEquals("6.7.8.9", servers[0].host)
        assertEquals("Cheio de Flags", servers[0].name)
        assertEquals("5/50", servers[0].playersLabel)
        assertEquals("1.7", servers[0].version)
        assertFalse(servers[0].passworded)
    }

    // --------------------------------------------------------------- JSON

    @Test
    fun `le lista mestra JSON oficial`() {
        val json = """
            [
              {"ip":"198.245.55.243","port":22003,"players":0,"maxplayers":100,
               "name":"Free Valley | Gang War","version":"1.7","password":1,"keep":1},
              {"ip":"51.81.48.91","port":22004,"players":3,"maxplayers":30,
               "name":"ARGENTINA ROLEPLAY","version":"1.7","password":0},
              {"ip":"invalido","port":0}
            ]
        """.trimIndent()

        val servers = list.parseJson(json)

        assertEquals(2, servers.size)
        assertEquals("Free Valley | Gang War", servers[0].name)
        assertEquals("198.245.55.243:22003", servers[0].address)
        assertEquals(100, servers[0].maxPlayers)
        assertTrue(servers[0].passworded)
        assertEquals("mtasa://51.81.48.91:22004", servers[1].connectUri)
        assertFalse(servers[1].passworded)
    }

    @Test
    fun `usa o protocolo ASE e a URL oficial da lista mestra`() {
        assertEquals("https://master.multitheftauto.com/ase/mta/", MtaMasterList.ASE_URL)
        assertEquals("https://mtasa.com/api/", MtaMasterList.JSON_URL)
        assertEquals("Lista mestra ASE · master.multitheftauto.com", MasterListSource.ASE.label)
    }
}
