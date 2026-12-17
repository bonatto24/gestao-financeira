package com.gestaofinanceira.security;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ClientIpResolverTest {

    @Test
    void ignoraIpForjadoPeloCliente() {
        // o cliente mandou "1.1.1.1"; o proxy acrescentou o IP real ao fim
        assertEquals("200.1.2.3", new ClientIpResolver(1).resolve("1.1.1.1, 200.1.2.3", "10.0.0.1"));
    }

    @Test
    void doisProxiesPulamUmNivel() {
        assertEquals("200.1.2.3", new ClientIpResolver(2).resolve("9.9.9.9, 200.1.2.3, 172.16.0.1", "10.0.0.1"));
    }

    @Test
    void semCabecalhoOuSemProxyUsaEnderecoDaConexao() {
        assertEquals("10.0.0.1", new ClientIpResolver(1).resolve(null, "10.0.0.1"));
        assertEquals("10.0.0.1", new ClientIpResolver(0).resolve("1.1.1.1", "10.0.0.1"));
        assertEquals("unknown", new ClientIpResolver(1).resolve("", null));
    }

    @Test
    void limitaOTamanho() {
        String longo = "x".repeat(200);
        assertEquals(64, new ClientIpResolver(1).resolve(longo, "10.0.0.1").length());
    }
}
