package com.gestaofinanceira.conta;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Preços dos planos (configuráveis por ambiente) e texto de apresentação para as páginas públicas. */
@Component
public class PlanoCatalogo {

    private final BigDecimal plus;
    private final BigDecimal familia;
    private final int testeDias;

    public PlanoCatalogo(@Value("${app.planos.plus.preco:14.90}") BigDecimal plus,
                         @Value("${app.planos.familia.preco:24.90}") BigDecimal familia,
                         @Value("${app.planos.teste-dias:14}") int testeDias) {
        this.plus = plus.setScale(2, RoundingMode.HALF_UP);
        this.familia = familia.setScale(2, RoundingMode.HALF_UP);
        this.testeDias = testeDias;
    }

    public BigDecimal preco(Plano p) {
        return switch (p) {
            case GRATIS -> BigDecimal.ZERO.setScale(2);
            case PLUS -> plus;
            case FAMILIA -> familia;
        };
    }

    /** "R$ 14,90" */
    public String precoTexto(Plano p) {
        return "R$ " + preco(p).toPlainString().replace('.', ',');
    }

    public BigDecimal plus() {
        return plus;
    }

    public BigDecimal familia() {
        return familia;
    }

    public int testeDias() {
        return testeDias;
    }
}
