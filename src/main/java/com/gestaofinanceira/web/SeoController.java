package com.gestaofinanceira.web;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** robots.txt e sitemap.xml: só as páginas públicas aparecem para os buscadores; o app e a API ficam de fora. */
@RestController
public class SeoController {

    private final Site site;

    public SeoController(ModeloGlobal modelo) {
        this.site = modelo.site();
    }

    @GetMapping(value = "/robots.txt", produces = MediaType.TEXT_PLAIN_VALUE)
    public String robots() {
        return "User-agent: *\nAllow: /\nDisallow: /app\nDisallow: /api/\nDisallow: /conta\nDisallow: /admin\nDisallow: /webhook/\n\n"
                + "Sitemap: " + site.baseUrl() + "/sitemap.xml\n";
    }

    @GetMapping(value = "/sitemap.xml", produces = MediaType.APPLICATION_XML_VALUE)
    public String sitemap() {
        StringBuilder sb = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<urlset xmlns=\"http://www.sitemaps.org/schemas/sitemap/0.9\">\n");
        for (String p : new String[]{"/", "/precos", "/cadastro", "/termos", "/privacidade"}) {
            sb.append("  <url><loc>").append(site.baseUrl()).append(p).append("</loc></url>\n");
        }
        return sb.append("</urlset>\n").toString();
    }
}
