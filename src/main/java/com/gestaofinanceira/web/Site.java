package com.gestaofinanceira.web;

/** Dados do site usados em todas as páginas (nome, endereço público e responsável pelo serviço). */
public record Site(String nome, String baseUrl, String empresa, String documento, String contato) {

    public boolean temContato() {
        return contato != null && !contato.isBlank();
    }

    public boolean temDocumento() {
        return documento != null && !documento.isBlank();
    }
}
