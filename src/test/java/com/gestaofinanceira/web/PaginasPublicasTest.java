package com.gestaofinanceira.web;

import com.gestaofinanceira.conta.Plano;
import com.gestaofinanceira.conta.PlanoCatalogo;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Divulgação, preços, termos e cadastro: as páginas abertas renderizam, têm os cabeçalhos de segurança e a área logada pede login. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PaginasPublicasTest {

    @Autowired MockMvc mvc;
    @Autowired PlanoCatalogo catalogo;

    @Test
    void paginasAbertasRenderizam() throws Exception {
        for (String caminho : new String[]{"/", "/precos", "/termos", "/privacidade", "/entrar", "/cadastro", "/esqueci-senha"}) {
            mvc.perform(get(caminho))
                    .andExpect(status().isOk())
                    .andExpect(content().contentTypeCompatibleWith("text/html"))
                    .andExpect(content().string(containsString("</html>")));
        }
    }

    @Test
    void landingMostraOsPrecosDoCatalogoEOCicloDoMercado() throws Exception {
        mvc.perform(get("/precos"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(catalogo.precoTexto(Plano.PLUS))))
                .andExpect(content().string(containsString(catalogo.precoTexto(Plano.FAMILIA))));
        mvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("20")));
    }

    @Test
    void robotsESitemapApontamParaOSite() throws Exception {
        mvc.perform(get("/robots.txt"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Sitemap:")))
                .andExpect(content().string(containsString("Disallow: /app")));
        mvc.perform(get("/sitemap.xml"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<urlset")))
                .andExpect(content().string(containsString("/precos")))
                .andExpect(content().string(not(containsString("/admin"))));
    }

    @Test
    void cabecalhosDeSegurancaEstaoEmTodasAsRespostas() throws Exception {
        mvc.perform(get("/"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("Referrer-Policy", "strict-origin-when-cross-origin"))
                .andExpect(header().string("Content-Security-Policy", containsString("frame-ancestors 'none'")))
                .andExpect(header().string("Content-Security-Policy", containsString("script-src 'self'")))
                .andExpect(header().string("Content-Security-Policy", containsString("object-src 'none'")))
                .andExpect(header().exists("Permissions-Policy"));
    }

    @Test
    void areaLogadaEAdminPedemLogin() throws Exception {
        // o navegador sempre manda Accept: text/html; sem ele o Spring Security responde 401 em vez de redirecionar
        for (String caminho : new String[]{"/app", "/conta", "/admin"}) {
            mvc.perform(get(caminho).accept(MediaType.TEXT_HTML))
                    .andExpect(status().is3xxRedirection()).andExpect(redirectedUrlPattern("**/entrar"));
        }
        mvc.perform(get("/app/js/app.js").accept(MediaType.TEXT_HTML)).andExpect(status().is3xxRedirection());
        mvc.perform(get("/app/js/app.js")).andExpect(status().is4xxClientError());
    }

    @Test
    void apiSemLoginResponde401EmVezDeRedirecionar() throws Exception {
        mvc.perform(get("/api/estado")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/mercado/config")).andExpect(status().isUnauthorized());
    }

    @Test
    void healthCheckEstaAbertoMasOutrosEndpointsDoActuatorNao() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
        for (String caminho : new String[]{"/actuator/env", "/actuator/beans", "/actuator/heapdump", "/actuator/mappings"}) {
            mvc.perform(get(caminho)).andExpect(result -> assertNotEquals(200, result.getResponse().getStatus(), caminho));
        }
    }
}
