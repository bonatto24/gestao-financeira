package com.gestaofinanceira.invest;

import com.gestaofinanceira.conta.Usuario;
import com.gestaofinanceira.conta.UsuarioRepository;
import com.gestaofinanceira.fin.Db;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * Atualiza as cotações de todas as carteiras das contas com plano que inclui a atualização automática.
 * Desligado por padrão: ligue com {@code APP_COTACOES_AGENDADOR=true}. Em mais de uma instância, deixe ligado em apenas uma.
 */
@Component
@ConditionalOnProperty(name = "app.cotacoes.agendador", havingValue = "true")
public class CotacaoAgendador {

    private static final Logger LOG = LoggerFactory.getLogger(CotacaoAgendador.class);

    private final UsuarioRepository usuarios;
    private final Db db;
    private final CotacaoService cotacoes;
    private final Clock clock;

    public CotacaoAgendador(UsuarioRepository usuarios, Db db, CotacaoService cotacoes, Clock clock) {
        this.usuarios = usuarios;
        this.db = db;
        this.cotacoes = cotacoes;
        this.clock = clock;
    }

    /** Dias úteis, depois do fechamento do pregão (18h30, fuso do app). */
    @Scheduled(cron = "${app.cotacoes.cron:0 30 18 * * MON-FRI}", zone = "${app.zone:America/Sao_Paulo}")
    public void atualizarTudo() {
        int pessoas = 0;
        int falhas = 0;
        LocalDateTime agora = LocalDateTime.now(clock);
        for (Usuario u : usuarios.findAll()) {
            if (!u.isEnabled() || !u.planoEfetivo(agora).cotacoesAutomaticas()) {
                continue;
            }
            List<Map<String, Object>> doConta = db.rows("SELECT id FROM pessoas WHERE conta_id=?", u.getId());
            for (Map<String, Object> p : doConta) {
                try {
                    cotacoes.atualizarPessoa(((Number) p.get("id")).longValue());
                    pessoas++;
                } catch (Exception e) {
                    falhas++;
                    LOG.warn("Cotações da pessoa {} não atualizaram: {}", p.get("id"), e.getMessage());
                }
            }
        }
        try {
            cotacoes.atualizarIndices();
        } catch (Exception e) {
            LOG.warn("Índices não atualizaram: {}", e.getMessage());
        }
        LOG.info("Atualização agendada de cotações: {} carteira(s), {} falha(s).", pessoas, falhas);
    }
}
