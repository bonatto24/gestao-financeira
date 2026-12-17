package com.gestaofinanceira.security;

import com.gestaofinanceira.conta.Usuario;
import com.gestaofinanceira.conta.UsuarioRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Optional;

/**
 * Recarrega a conta logada a cada requisição. Sem isto, uma assinatura recém-confirmada (ou cancelada)
 * só valeria depois de sair e entrar de novo, e uma conta desativada continuaria usando o app até a sessão expirar.
 * Não é um @Component de propósito: é registrado só dentro da cadeia do Spring Security.
 */
public class UsuarioPrincipalRefreshFilter extends OncePerRequestFilter {

    private final UsuarioRepository repo;

    public UsuarioPrincipalRefreshFilter(UsuarioRepository repo) {
        this.repo = repo;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        Authentication atual = SecurityContextHolder.getContext().getAuthentication();
        if (atual != null && atual.isAuthenticated() && atual.getPrincipal() instanceof Usuario principal
                && principal.getId() != null) {
            Optional<Usuario> novo = repo.findById(principal.getId());
            if (novo.isPresent() && novo.get().isEnabled()) {
                Usuario u = novo.get();
                UsernamePasswordAuthenticationToken renovado =
                        UsernamePasswordAuthenticationToken.authenticated(u, null, u.getAuthorities());
                renovado.setDetails(atual.getDetails());
                SecurityContextHolder.getContext().setAuthentication(renovado);
            } else {
                // conta removida ou desativada: derruba a sessão
                SecurityContextHolder.clearContext();
                HttpSession sessao = request.getSession(false);
                if (sessao != null) {
                    sessao.invalidate();
                }
            }
        }
        chain.doFilter(request, response);
    }
}
