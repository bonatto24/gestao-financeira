package com.gestaofinanceira.api;

/** Erro de regra de negócio/validação devolvido ao front-end como {"erro": "..."} com o status HTTP indicado. */
public class ErroApi extends RuntimeException {

    private static final long serialVersionUID = 1L;
    private final int status;

    public ErroApi(String mensagem) {
        this(mensagem, 400);
    }

    public ErroApi(String mensagem, int status) {
        super(mensagem);
        this.status = status;
    }

    public int status() {
        return status;
    }
}
