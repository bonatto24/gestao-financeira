package com.gestaofinanceira.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gestaofinanceira.conta.AuditService;
import com.gestaofinanceira.importar.ImportadorLegado;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.Map;

/** Rotas da conta que não são de uma pessoa específica: por enquanto, a importação do backup pelo administrador. */
@Component
public class ApiConta implements Rotas.Modulo {

    private final ImportadorLegado importador;
    private final ObjectMapper json;
    private final AuditService auditoria;
    private final int cicloDiaPadrao;

    public ApiConta(ImportadorLegado importador, ObjectMapper json, AuditService auditoria,
                    @Value("${app.legacy-import.mercado-ciclo-dia:20}") int cicloDiaPadrao) {
        this.importador = importador;
        this.json = json;
        this.auditoria = auditoria;
        this.cicloDiaPadrao = cicloDiaPadrao;
    }

    @Override
    public void registrar(Rotas r) {
        // O corpo é o próprio arquivo de backup (.json). Só o administrador, e só numa conta ainda sem dados.
        r.add("POST", "/api/conta/importar-backup", (q, g) -> {
            Object papel = q.db.val("SELECT papel FROM usuarios WHERE id=?", q.contaId);
            if (!"ADMIN".equals(papel)) {
                throw new ErroApi("Só o administrador pode importar um backup.", 403);
            }
            if (q.bruto.length == 0) {
                throw new ErroApi("Escolha o arquivo de backup (.json).");
            }
            JsonNode raiz;
            try {
                raiz = json.readTree(q.bruto);
            } catch (IOException e) {
                throw new ErroApi("O arquivo não é um JSON válido. Use o arquivo gerado por “Baixar cópia dos dados”.");
            }
            int dia = cicloDiaPadrao;
            String informado = q.q("ciclo_dia").trim();
            if (!informado.isEmpty()) {
                try {
                    dia = Integer.parseInt(informado);
                } catch (NumberFormatException e) {
                    throw new ErroApi("Informe o dia do ciclo do mercado como um número de 1 a 28.");
                }
                if (dia < 1 || dia > 28) {
                    throw new ErroApi("O ciclo do mercado começa entre o dia 1 e o dia 28.");
                }
            }
            Map<String, Object> resumo = importador.importarEmContaSemDados(q.contaId, raiz, dia);
            Object login = q.db.val("SELECT login FROM usuarios WHERE id=?", q.contaId);
            auditoria.registrar(q.contaId, String.valueOf(login), "IMPORTAR_BACKUP", "conta", String.valueOf(q.contaId),
                    String.valueOf(resumo), null);
            return resumo;
        });
    }
}
