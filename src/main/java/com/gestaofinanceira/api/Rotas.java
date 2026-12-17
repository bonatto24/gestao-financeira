package com.gestaofinanceira.api;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Tabela de rotas (método + expressão regular no caminho), no mesmo espírito do despachante da versão Python. */
public final class Rotas {

    @FunctionalInterface
    public interface Handler {
        Object run(Req r, String[] g) throws Exception;
    }

    /** Módulos de rotas (financeiro, investimentos, mercado...) se registram aqui. */
    public interface Modulo {
        void registrar(Rotas rotas);
    }

    private record Rota(String metodo, Pattern padrao, Handler handler) { }

    private final List<Rota> rotas = new ArrayList<>();

    public void add(String metodo, String padrao, Handler h) {
        rotas.add(new Rota(metodo, Pattern.compile("^" + padrao + "$"), h));
    }

    public Object despachar(Req req) throws Exception {
        if (("POST".equals(req.metodo) || "PUT".equals(req.metodo)) && req.corpo == null && req.bruto.length > 0
                && !req.caminho.startsWith("/api/importar")) {
            throw new ErroApi("Corpo inválido: envie um objeto JSON.");
        }
        boolean achouCaminho = false;
        for (Rota r : rotas) {
            Matcher m = r.padrao().matcher(req.caminho);
            if (!m.matches()) {
                continue;
            }
            achouCaminho = true;
            if (r.metodo().equals(req.metodo)) {
                String[] g = new String[m.groupCount()];
                for (int i = 0; i < g.length; i++) {
                    g[i] = m.group(i + 1);
                }
                return r.handler().run(req, g);
            }
        }
        if (achouCaminho) {
            throw new ErroApi("Método não permitido.", 405);
        }
        throw new ErroApi("Rota não encontrada.", 404);
    }

    public int tamanho() {
        return rotas.size();
    }
}
