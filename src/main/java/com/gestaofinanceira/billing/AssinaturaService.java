package com.gestaofinanceira.billing;

import com.gestaofinanceira.api.ErroApi;
import com.gestaofinanceira.conta.AuditService;
import com.gestaofinanceira.conta.Plano;
import com.gestaofinanceira.conta.PlanoCatalogo;
import com.gestaofinanceira.conta.Usuario;
import com.gestaofinanceira.conta.UsuarioService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Assinatura mensal no Mercado Pago: iniciar, cancelar e aplicar as notificações (webhook). */
@Service
public class AssinaturaService {

    private static final Logger log = LoggerFactory.getLogger(AssinaturaService.class);
    private static final Pattern REFERENCIA = Pattern.compile("USER-(\\d{1,18})-PLAN-(PLUS|FAMILIA)");

    private final MercadoPagoApi mp;
    private final UsuarioService usuarios;
    private final PlanoCatalogo catalogo;
    private final AuditService audit;
    private final String baseUrl;

    public AssinaturaService(MercadoPagoApi mp, UsuarioService usuarios, PlanoCatalogo catalogo, AuditService audit,
                             @Value("${app.base-url:http://localhost:8080}") String baseUrl) {
        this.mp = mp;
        this.usuarios = usuarios;
        this.catalogo = catalogo;
        this.audit = audit;
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    }

    public static String referencia(long usuarioId, Plano plano) {
        return "USER-" + usuarioId + "-PLAN-" + plano.name();
    }

    /** Cria a assinatura e devolve o link de pagamento do Mercado Pago para onde o usuário deve ser enviado. */
    public String iniciar(Usuario u, Plano plano, String ip) {
        if (!plano.pago()) {
            throw new ErroApi("Escolha um plano pago.");
        }
        if (u.isAdmin()) {
            throw new ErroApi("A conta de administrador já tem todos os recursos.");
        }
        if (!mp.configurado()) {
            throw new ErroApi("Os pagamentos ainda não estão ativos neste ambiente.", 503);
        }
        if (u.getEmail() == null || u.getEmail().isBlank()) {
            throw new ErroApi("Cadastre um e-mail na conta antes de assinar.");
        }
        try {
            MercadoPagoApi.Assinatura a = mp.criar("Gestão Financeira — plano " + plano.rotulo(), referencia(u.getId(), plano),
                    u.getEmail(), catalogo.preco(plano), baseUrl + "/conta?assinatura=retorno");
            if (a.linkDePagamento().isEmpty() || !a.linkDePagamento().startsWith("https://")) {
                throw new IOException("Resposta sem link de pagamento.");
            }
            usuarios.marcarPlanoPendente(u.getId(), plano);
            audit.registrar(u.getId(), u.getLogin(), "ASSINATURA_INICIADA", "usuario", String.valueOf(u.getId()), plano.name(), ip);
            return a.linkDePagamento();
        } catch (IOException e) {
            log.error("Falha ao criar assinatura no Mercado Pago: {}", e.getMessage());
            throw new ErroApi("Não foi possível iniciar a assinatura agora. Tente novamente em instantes.", 502);
        }
    }

    public void cancelar(Usuario u, String ip) {
        if (u.getMpPreapprovalId() == null || u.getMpPreapprovalId().isBlank()) {
            throw new ErroApi("Você não tem assinatura ativa.");
        }
        if (!mp.configurado()) {
            throw new ErroApi("Os pagamentos ainda não estão ativos neste ambiente.", 503);
        }
        try {
            mp.cancelar(u.getMpPreapprovalId());
            usuarios.aplicarAssinatura(u.getId(), Plano.de(u.getPlano()), u.getMpPreapprovalId(), "cancelled");
            audit.registrar(u.getId(), u.getLogin(), "ASSINATURA_CANCELADA_PELO_USUARIO", "usuario", String.valueOf(u.getId()), null, ip);
        } catch (IOException e) {
            log.error("Falha ao cancelar assinatura: {}", e.getMessage());
            throw new ErroApi("Não foi possível cancelar agora. Tente novamente em instantes.", 502);
        }
    }

    /**
     * Aplica uma notificação já autenticada (assinatura HMAC conferida pelo controller). O corpo da notificação
     * só diz QUAL assinatura mudou; o estado verdadeiro é buscado na API do Mercado Pago.
     */
    public boolean processar(String tipo, String preapprovalId) {
        if (tipo == null || !tipo.startsWith("subscription_preapproval") || preapprovalId == null || preapprovalId.isBlank()) {
            return false;   // outros tipos (pagamentos avulsos etc.) não interessam aqui
        }
        try {
            MercadoPagoApi.Assinatura a = mp.consultar(preapprovalId);
            Matcher m = REFERENCIA.matcher(a.referenciaExterna());
            if (!m.matches()) {
                log.warn("Notificação de assinatura com referência desconhecida.");
                return false;
            }
            long usuarioId = Long.parseLong(m.group(1));
            Plano plano = Plano.valueOf(m.group(2));
            return usuarios.aplicarAssinatura(usuarioId, plano, a.id(), a.status());
        } catch (IOException e) {
            log.error("Falha ao consultar assinatura {}: {}", preapprovalId, e.getMessage());
            throw new ErroApi("Falha ao consultar o Mercado Pago.", 502);
        }
    }
}
