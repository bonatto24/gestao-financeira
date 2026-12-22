package com.gestaofinanceira.conta;

/**
 * Planos de assinatura. Os limites ficam aqui (versionados e testados); o preço é configurável
 * por ambiente em {@code app.planos.*.preco} (ver PlanoCatalogo).
 */
public enum Plano {

    GRATIS("Grátis", 1, 10, false, false, false, false, false),
    PLUS("Plus", 3, Integer.MAX_VALUE, true, true, true, true, true),
    FAMILIA("Família", 6, Integer.MAX_VALUE, true, true, true, true, true);

    private final String rotulo;
    private final int maxPessoas;
    private final int maxAtivos;
    private final boolean cotacoesAutomaticas;
    private final boolean projecoesEFerramentas;   // projeções, proventos, DARF, benchmark
    private final boolean exportarCsv;
    private final boolean mercadoCiclo;            // ciclo personalizado + várias pessoas no mercado
    private final boolean visaoGeral;

    Plano(String rotulo, int maxPessoas, int maxAtivos, boolean cotacoesAutomaticas,
          boolean projecoesEFerramentas, boolean exportarCsv, boolean mercadoCiclo, boolean visaoGeral) {
        this.rotulo = rotulo;
        this.maxPessoas = maxPessoas;
        this.maxAtivos = maxAtivos;
        this.cotacoesAutomaticas = cotacoesAutomaticas;
        this.projecoesEFerramentas = projecoesEFerramentas;
        this.exportarCsv = exportarCsv;
        this.mercadoCiclo = mercadoCiclo;
        this.visaoGeral = visaoGeral;
    }

    public String rotulo() { return rotulo; }
    public int maxPessoas() { return maxPessoas; }
    public int maxAtivos() { return maxAtivos; }
    public boolean cotacoesAutomaticas() { return cotacoesAutomaticas; }
    public boolean projecoesEFerramentas() { return projecoesEFerramentas; }
    public boolean exportarCsv() { return exportarCsv; }
    public boolean mercadoCiclo() { return mercadoCiclo; }
    public boolean visaoGeral() { return visaoGeral; }

    public boolean pago() {
        return this != GRATIS;
    }

    public static Plano de(String nome) {
        if (nome == null) {
            return GRATIS;
        }
        try {
            return valueOf(nome.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return GRATIS;
        }
    }
}
