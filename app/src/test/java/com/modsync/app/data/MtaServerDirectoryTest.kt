package com.modsync.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class MtaServerDirectoryTest {

    private val directory = MtaServerDirectory()

    @Test
    fun `le lista JSON-LD da comunidade`() {
        val html = """
            <html><head>
            <script type="application/ld+json">
            {
              "@type": "ItemList",
              "itemListElement": [
                {"@type":"ListItem","position":1,"item":{"@type":"GameServer","name":"Server A","playersOnline":10,"serverStatus":"Online","url":"1.2.3.4:22003"}},
                {"@type":"ListItem","position":2,"item":{"@type":"GameServer","name":"Server &amp; B","playersOnline":5,"url":"5.6.7.8:22005"}}
              ]
            }
            </script>
            </head><body></body></html>
        """.trimIndent()

        val servers = directory.parse(html)

        assertEquals(2, servers.size)
        assertEquals("Server A", servers[0].name)
        assertEquals("1.2.3.4:22003", servers[0].address)
        assertEquals(10, servers[0].players)
        assertEquals("Server & B", servers[1].name)
        assertEquals("mtasa://5.6.7.8:22005", servers[1].connectUri)
    }

    @Test
    fun `usa fallback quando nao ha JSON-LD`() {
        val html = "<table><tr><td>9.8.7.6:22003</td></tr><tr><td>9.8.7.6:22003</td></tr></table>"
        val servers = directory.parse(html)
        assertEquals(1, servers.size)
        assertEquals("9.8.7.6", servers[0].host)
    }

    @Test
    fun `ignora portas invalidas`() {
        val servers = directory.parse("1.2.3.4:99999 5.6.7.8:22003")
        assertEquals(1, servers.size)
        assertEquals("5.6.7.8:22003", servers[0].address)
    }
}
