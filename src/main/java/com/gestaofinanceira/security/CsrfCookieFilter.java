package com.gestaofinanceira.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * O Spring Security 6 só carrega o token CSRF quando alguém o lê. Este filtro o lê em toda resposta,
 * assim o cookie XSRF-TOKEN sempre chega ao navegador e o front-end (JS) pode devolvê-lo no cabeçalho X-XSRF-TOKEN.
 */
public class CsrfCookieFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        Object attr = request.getAttribute("_csrf");
        if (attr instanceof CsrfToken token) {
            token.getToken();
        }
        chain.doFilter(request, response);
    }
}
