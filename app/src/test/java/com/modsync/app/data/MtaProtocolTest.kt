package com.modsync.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MtaProtocolTest {

    @Test
    fun `monta URI mtasa e portas derivadas`() {
        assertEquals("mtasa://1.2.3.4:22003", MtaProtocol.connectUri("1.2.3.4", 22003))
        assertEquals(22005, MtaProtocol.httpPort(22003))
        assertEquals(22126, MtaProtocol.asePort(22003))
        assertEquals(22007, MtaProtocol.httpPort(22005))
    }

    @Test
    fun `interpreta enderecos colados`() {
        assertEquals("1.2.3.4" to 22003, MtaProtocol.parseAddress("1.2.3.4:22003"))
        assertEquals("1.2.3.4" to 22003, MtaProtocol.parseAddress("mtasa://1.2.3.4:22003"))
        assertEquals("1.2.3.4" to 22003, MtaProtocol.parseAddress(" 1.2.3.4 "))
        assertEquals("meuserver.com" to 22100, MtaProtocol.parseAddress("meuserver.com:22100/"))
        assertNull(MtaProtocol.parseAddress("1.2.3.4:abc"))
        assertNull(MtaProtocol.parseAddress("1.2.3.4:70000"))
    }
}
