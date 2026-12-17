package com.gestaofinanceira.web;

import com.gestaofinanceira.conta.Plano;
import com.gestaofinanceira.conta.PlanoCatalogo;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

/** Atributos disponíveis em todas as páginas Thymeleaf. */
@ControllerAdvice(annotations = org.springframework.stereotype.Controller.class)
public class ModeloGlobal {

    private final Site site;
    private final PlanoCatalogo catalogo;

    public ModeloGlobal(@Value("${app.name:Gestão Financeira}") String nome,
                        @Value("${app.base-url:http://localhost:8080}") String baseUrl,
                        @Value("${app.empresa.nome:Pedro Bonatto}") String empresa,
                        @Value("${app.empresa.documento:}") String documento,
                        @Value("${app.empresa.email:}") String contato,
                        PlanoCatalogo catalogo) {
        String url = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.site = new Site(nome, url, empresa, documento, contato);
        this.catalogo = catalogo;
    }

    @ModelAttribute("site")
    public Site site() {
        return site;
    }

    @ModelAttribute("catalogo")
    public PlanoCatalogo catalogo() {
        return catalogo;
    }

    @ModelAttribute("planos")
    public Plano[] planos() {
        return Plano.values();
    }
}
