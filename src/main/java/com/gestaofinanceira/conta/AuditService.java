package com.gestaofinanceira.conta;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

/**
 * Trilha de auditoria: quem fez o quê e de qual IP (login, falhas, cadastro, troca de senha, assinatura...).
 * A gravação é assíncrona e nunca derruba a requisição.
 */
@Service
public class AuditService {

    private static final Logger log = LoggerFactory.getLogger(AuditService.class);

    private final JdbcTemplate jdbc;

    public AuditService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Async
    public void registrar(Long usuarioId, String ator, String acao, String entidade, String entidadeId,
                          String detalhe, String ip) {
        try {
            jdbc.update("INSERT INTO auditoria (usuario_id, ator, acao, entidade, entidade_id, detalhe, ip) "
                            + "VALUES (?,?,?,?,?,?,?)",
                    usuarioId, cortar(ator, 80), cortar(acao, 60), cortar(entidade, 60), cortar(entidadeId, 60),
                    cortar(detalhe, 500), cortar(ip, 64));
        } catch (Exception e) {
            log.warn("Falha ao gravar auditoria ({}): {}", acao, e.getMessage());
        }
    }

    private static String cortar(String s, int max) {
        if (s == null) {
            return null;
        }
        return s.length() > max ? s.substring(0, max) : s;
    }
}
