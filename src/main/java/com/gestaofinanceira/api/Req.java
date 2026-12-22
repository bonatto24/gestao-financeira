package com.gestaofinanceira.api;

import com.gestaofinanceira.conta.Plano;
import com.gestaofinanceira.fin.Db;

import java.util.Collections;
import java.util.Map;

/** Uma chamada da API já decodificada: quem chama (conta e plano), rota, query e corpo JSON. */
public final class Req {

    public final Db db;
    public final long contaId;
    public final Plano plano;
    public final String metodo;
    public final String caminho;
    public final Map<String, String> query;
    /** Corpo JSON (objeto) ou null. */
    public final Map<String, Object> corpo;
    public final byte[] bruto;

    public Req(Db db, long contaId, Plano plano, String metodo, String caminho, Map<String, String> query,
               Map<String, Object> corpo, byte[] bruto) {
        this.db = db;
        this.contaId = contaId;
        this.plano = plano;
        this.metodo = metodo;
        this.caminho = caminho;
        this.query = query == null ? Collections.emptyMap() : query;
        this.corpo = corpo;
        this.bruto = bruto == null ? new byte[0] : bruto;
    }

    public Map<String, Object> corpoOuVazio() {
        return corpo == null ? Collections.emptyMap() : corpo;
    }

    public String q(String nome) {
        String v = query.get(nome);
        return v == null ? "" : v;
    }

    /** Garante que a pessoa pertence à conta que fez a chamada (isolamento entre contas). */
    public void checarPessoa(long pid) {
        if (!db.existe("SELECT 1 FROM pessoas WHERE id=? AND conta_id=?", pid, contaId)) {
            throw new ErroApi("Pessoa não encontrada.", 404);
        }
    }

    /** Exige um recurso do plano; devolve 402 (pagamento necessário) com mensagem clara. */
    public void exigir(boolean permitido, String recurso) {
        if (!permitido) {
            throw new ErroApi(recurso + " faz parte dos planos Plus e Família. Veja os planos em Conta → Assinatura.", 402);
        }
    }
}
