package com.gestaofinanceira.billing;

import com.gestaofinanceira.TestesSuporte;
import com.gestaofinanceira.api.ErroApi;
import com.gestaofinanceira.conta.Plano;
import com.gestaofinanceira.conta.Usuario;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Cobrança com o Mercado Pago simulado: webhook assinado (HMAC), início e cancelamento da assinatura. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestesSuporte.class)
class WebhookAssinaturaTest {

    private static final String SEGREDO = "segredo-de-teste";   // application-test.properties

    @Autowired MockMvc mvc;
    @Autowired TestesSuporte suporte;
    @Autowired AssinaturaService assinaturas;
    @MockitoBean MercadoPagoApi mp;

    private static String assinar(String dataId, String requestId, String ts) throws Exception {
        String manifesto = "id:" + dataId.toLowerCase() + ";request-id:" + requestId + ";ts:" + ts + ";";
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(SEGREDO.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return "ts=" + ts + ",v1=" + HexFormat.of().formatHex(mac.doFinal(manifesto.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void semAssinaturaOuComAssinaturaInvalidaEhRecusado() throws Exception {
        mvc.perform(post("/webhook/mp/subscription?type=subscription_preapproval&data.id=abc123"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/webhook/mp/subscription?type=subscription_preapproval&data.id=abc123")
                        .header("x-request-id", "r1").header("x-signature", "ts=1700000000,v1=" + "0".repeat(64)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void assinaturaValidaAtivaOPlanoQueOMercadoPagoConfirma() throws Exception {
        Usuario u = suporte.contaGratis();
        when(mp.consultar("pre123abc")).thenReturn(new MercadoPagoApi.Assinatura("pre123abc", "authorized", "",
                AssinaturaService.referencia(u.getId(), Plano.FAMILIA)));
        mvc.perform(post("/webhook/mp/subscription?type=subscription_preapproval&data.id=pre123abc")
                        .header("x-request-id", "req-1").header("x-signature", assinar("pre123abc", "req-1", "1700000001")))
                .andExpect(status().isOk());
        Usuario depois = suporte.recarregar(u);
        assertEquals("FAMILIA", depois.getPlano());
        assertEquals("ACTIVE", depois.getAssinaturaStatus());
        assertEquals("pre123abc", depois.getMpPreapprovalId());
    }

    @Test
    void oCorpoDaNotificacaoNuncaDefineOPlano() throws Exception {
        Usuario u = suporte.contaGratis();
        // o Mercado Pago responde que a assinatura NÃO está autorizada: o plano não muda, mesmo com notificação válida
        when(mp.consultar("pre999")).thenReturn(new MercadoPagoApi.Assinatura("pre999", "pending", "",
                AssinaturaService.referencia(u.getId(), Plano.FAMILIA)));
        mvc.perform(post("/webhook/mp/subscription?type=subscription_preapproval&data.id=pre999")
                        .header("x-request-id", "req-2").header("x-signature", assinar("pre999", "req-2", "1700000002")))
                .andExpect(status().isOk());
        assertEquals("GRATIS", suporte.recarregar(u).getPlano());
    }

    @Test
    void referenciaDesconhecidaEhIgnorada() throws Exception {
        when(mp.consultar("pre555")).thenReturn(new MercadoPagoApi.Assinatura("pre555", "authorized", "", "OUTRO-SISTEMA-1"));
        mvc.perform(post("/webhook/mp/subscription?type=subscription_preapproval&data.id=pre555")
                        .header("x-request-id", "req-3").header("x-signature", assinar("pre555", "req-3", "1700000003")))
                .andExpect(status().isOk());
    }

    @Test
    void falhaAoConsultarOMercadoPagoPedeNovaTentativa() throws Exception {
        when(mp.consultar("pre777")).thenThrow(new IOException("fora do ar"));
        mvc.perform(post("/webhook/mp/subscription?type=subscription_preapproval&data.id=pre777")
                        .header("x-request-id", "req-4").header("x-signature", assinar("pre777", "req-4", "1700000004")))
                .andExpect(status().isBadGateway());
    }

    @Test
    void semSegredoConfiguradoOWebhookRecusaTudo() {
        MpWebhookController sem = new MpWebhookController(mock(AssinaturaService.class), "");
        ResponseEntity<String> r = sem.assinatura("ts=1,v1=00", "x", "id1", "subscription_preapproval");
        assertEquals(503, r.getStatusCode().value());
    }

    @Test
    void iniciarAssinaturaGuardaOPlanoPendenteEDevolveOLink() throws Exception {
        Usuario u = suporte.contaGratis();
        when(mp.configurado()).thenReturn(true);
        when(mp.criar(anyString(), anyString(), anyString(), any(BigDecimal.class), anyString()))
                .thenReturn(new MercadoPagoApi.Assinatura("pre1", "pending", "https://www.mercadopago.com.br/subscriptions/checkout?id=1", ""));
        String link = assinaturas.iniciar(u, Plano.PLUS, "127.0.0.1");
        assertTrue(link.startsWith("https://"));
        assertEquals("PLUS", suporte.recarregar(u).getMpPlanoPendente());
        assertEquals("GRATIS", suporte.recarregar(u).getPlano(), "pagar ainda não aconteceu: o plano só muda pelo webhook");
    }

    @Test
    void linkForaDeHttpsEhRecusado() throws Exception {
        Usuario u = suporte.contaGratis();
        when(mp.configurado()).thenReturn(true);
        when(mp.criar(anyString(), anyString(), anyString(), any(BigDecimal.class), anyString()))
                .thenReturn(new MercadoPagoApi.Assinatura("pre2", "pending", "http://malicioso.example/pagar", ""));
        ErroApi e = assertThrows(ErroApi.class, () -> assinaturas.iniciar(u, Plano.PLUS, "127.0.0.1"));
        assertEquals(502, e.status());
    }

    @Test
    void semMercadoPagoConfiguradoAAssinaturaNaoComeca() {
        Usuario u = suporte.contaGratis();
        when(mp.configurado()).thenReturn(false);
        ErroApi e = assertThrows(ErroApi.class, () -> assinaturas.iniciar(u, Plano.PLUS, "127.0.0.1"));
        assertEquals(503, e.status());
        assertThrows(ErroApi.class, () -> assinaturas.iniciar(u, Plano.GRATIS, "127.0.0.1"));
    }
}
