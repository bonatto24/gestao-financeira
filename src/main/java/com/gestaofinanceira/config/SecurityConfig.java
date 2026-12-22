package com.gestaofinanceira.config;

import com.gestaofinanceira.conta.Usuario;
import com.gestaofinanceira.conta.UsuarioRepository;
import com.gestaofinanceira.conta.UsuarioService;
import com.gestaofinanceira.security.ClientIpResolver;
import com.gestaofinanceira.security.CsrfCookieFilter;
import com.gestaofinanceira.security.UsuarioPrincipalRefreshFilter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.security.web.access.intercept.AuthorizationFilter;

/**
 * Segurança da aplicação (mesmos padrões do impulsoshop, numa cadeia só):
 * login por formulário, BCrypt, CSRF ligado (cookie XSRF-TOKEN lido pelo JavaScript), CSP restritiva
 * sem scripts inline, HSTS, X-Frame-Options, nosniff, Referrer-Policy, Permissions-Policy,
 * logout só por POST, bloqueio temporário após erros de senha e webhooks fora do CSRF (têm assinatura própria).
 * O limite de tentativas está em RateLimitFilter, que roda antes desta cadeia.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    /** Sem 'unsafe-inline' em script: o app e as páginas públicas usam apenas arquivos .js próprios. */
    static final String CONTENT_SECURITY_POLICY = String.join("; ",
            "default-src 'self'",
            "script-src 'self'",
            "style-src 'self' 'unsafe-inline'",
            "font-src 'self' data:",
            "img-src 'self' data:",
            "connect-src 'self'",
            "object-src 'none'",
            "base-uri 'self'",
            "form-action 'self'",
            "frame-ancestors 'none'");

    private final UsuarioService usuarioService;
    private final UsuarioRepository usuarioRepository;
    private final PasswordEncoder passwordEncoder;
    private final int trustedProxyHops;

    public SecurityConfig(UsuarioService usuarioService, UsuarioRepository usuarioRepository,
                          PasswordEncoder passwordEncoder,
                          @Value("${app.security.trusted-proxy-hops:1}") int trustedProxyHops) {
        this.usuarioService = usuarioService;
        this.usuarioRepository = usuarioRepository;
        this.passwordEncoder = passwordEncoder;
        this.trustedProxyHops = trustedProxyHops;
    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        ClientIpResolver ips = new ClientIpResolver(trustedProxyHops);
        http
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/", "/precos", "/termos", "/privacidade", "/entrar", "/cadastro",
                                 "/esqueci-senha", "/redefinir-senha", "/error",
                                 "/css/**", "/js/**", "/img/**", "/site/**",
                                 "/robots.txt", "/sitemap.xml", "/favicon.ico", "/favicon.svg").permitAll()
                .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                .requestMatchers("/webhook/**").permitAll()
                .requestMatchers("/admin/**").hasRole("ADMIN")
                .anyRequest().authenticated())
            .formLogin(form -> form
                .loginPage("/entrar")
                .loginProcessingUrl("/entrar")
                .usernameParameter("login")
                .passwordParameter("senha")
                .successHandler((req, res, auth) -> {
                    if (auth.getPrincipal() instanceof Usuario u) {
                        usuarioService.registrarSucesso(u, ips.resolve(req));
                    }
                    res.sendRedirect("/app");
                })
                .failureHandler((req, res, ex) -> {
                    usuarioService.registrarFalha(req.getParameter("login"), ips.resolve(req));
                    res.sendRedirect(ex instanceof LockedException ? "/entrar?bloqueado" : "/entrar?erro");
                })
                .permitAll())
            .logout(logout -> logout
                .logoutUrl("/sair")
                .logoutSuccessUrl("/?saiu")
                .invalidateHttpSession(true)
                .deleteCookies("JSESSIONID", "XSRF-TOKEN")
                .permitAll())
            .exceptionHandling(e -> e.defaultAuthenticationEntryPointFor(
                new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED),
                request -> request.getRequestURI().startsWith("/api/")))
            .csrf(csrf -> csrf
                .csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
                .csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler())
                // webhooks não têm sessão nem token CSRF: a autenticação deles é a assinatura x-signature
                .ignoringRequestMatchers("/webhook/**"))
            .addFilterAfter(new CsrfCookieFilter(), BasicAuthenticationFilter.class)
            .addFilterBefore(new UsuarioPrincipalRefreshFilter(usuarioRepository), AuthorizationFilter.class)
            .headers(this::securityHeaders)
            .authenticationProvider(authProvider());
        return http.build();
    }

    private void securityHeaders(HeadersConfigurer<HttpSecurity> h) {
        h.frameOptions(f -> f.deny())
         .httpStrictTransportSecurity(hsts -> hsts.includeSubDomains(true).maxAgeInSeconds(31536000))
         .contentTypeOptions(c -> { })
         .referrerPolicy(r -> r.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
         .contentSecurityPolicy(csp -> csp.policyDirectives(CONTENT_SECURITY_POLICY))
         .permissionsPolicy(p -> p.policy("geolocation=(), microphone=(), camera=(), payment=()"));
    }

    @Bean
    public DaoAuthenticationProvider authProvider() {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider();
        provider.setUserDetailsService(usuarioService);
        provider.setPasswordEncoder(passwordEncoder);
        return provider;
    }
}
