package com.gestaofinanceira.api;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** Monta a tabela de rotas com todos os módulos e executa cada chamada dentro de uma transação (erro = nada é gravado). */
@Service
public class ApiService {

    private final Rotas rotas = new Rotas();

    public ApiService(List<Rotas.Modulo> modulos) {
        modulos.forEach(m -> m.registrar(rotas));
    }

    @Transactional(rollbackFor = Exception.class)
    public Object executar(Req req) throws Exception {
        return rotas.despachar(req);
    }

    public int totalDeRotas() {
        return rotas.tamanho();
    }
}
