package com.gestaofinanceira.billing;

import com.gestaofinanceira.api.ErroApi;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Webhook de assinaturas do Mercado Pago. Fica fora do CSRF (não tem sessão), mas só aceita notificações com
 * x-signature válida. Sem segredo configurado a resposta é 503 (fail-closed): nada é aprovado "por falta de configuração".
 */
@RestController
@RequestMapping("/webhook/mp")
public class MpWebhookController {

    private static final Logger log = LoggerFactory.getLogger(MpWebhookController.class);

    private final AssinaturaService assinaturas;
    private final String segredo;

    public MpWebhookController(AssinaturaService assinaturas, @Value("${app.webhook.mp.secret:}") String segredo) {
        this.assinaturas = assinaturas;
        this.segredo = segredo == null ? "" : segredo.trim();
    }

    @PostMapping("/subscription")
    public ResponseEntity<String> assinatura(@RequestHeader(value = "x-signature", required = false) String assinatura,
                                             @RequestHeader(value = "x-request-id", required = false) String requestId,
                                             @RequestParam(value = "data.id", required = false) String dataId,
                                             @RequestParam(value = "type", required = false) String tipo) {
        if (segredo.isEmpty()) {
            log.error("Webhook do Mercado Pago recebido, mas MP_WEBHOOK_SECRET não está configurado: recusado.");
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body("webhook não configurado");
        }
        if (!MpSignatureValidator.isValid(segredo, assinatura, requestId, dataId)) {
            log.warn("Webhook do Mercado Pago com assinatura inválida.");
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("assinatura inválida");
        }
        try {
            assinaturas.processar(tipo, dataId);
        } catch (ErroApi e) {
            // 5xx faz o Mercado Pago tentar de novo mais tarde
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body("tente novamente");
        }
        return ResponseEntity.ok("ok");
    }
}
