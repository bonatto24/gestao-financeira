package com.gestaofinanceira.security;

import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.Refill;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Limite de requisições por IP (Bucket4j, em memória). É um Filter — e não um interceptor do
 * Spring MVC — para enxergar o POST de login, que o Spring Security trata antes do MVC.
 *
 * Limites por minuto e por IP:
 *   login 10 · cadastro 5 · recuperar senha 5 · API (escritas) 240 · API (leituras) 600 · webhook 120
 *
 * Com mais de uma instância seria preciso um cache distribuído (Redis): está nos próximos passos.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class RateLimitFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RateLimitFilter.class);
    private static final int MAX_TRACKED_KEYS = 50_000;

    enum Rule {
        LOGIN(10, false), REGISTER(5, false), RESET(5, false),
        API_WRITE(240, true), API_READ(600, true), WEBHOOK(120, false);

        final int perMinute;
        final boolean json;

        Rule(int perMinute, boolean json) {
            this.perMinute = perMinute;
            this.json = json;
        }
    }

    private final ClientIpResolver ipResolver;
    private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();

    public RateLimitFilter(@Value("${app.security.trusted-proxy-hops:1}") int trustedProxyHops) {
        this.ipResolver = new ClientIpResolver(trustedProxyHops);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        Rule rule = ruleFor(request.getMethod(), request.getRequestURI());
        if (rule != null) {
            String ip = ipResolver.resolve(request);
            if (buckets.size() > MAX_TRACKED_KEYS) {
                buckets.clear();
            }
            Bucket bucket = buckets.computeIfAbsent(rule.name() + "|" + ip, k -> newBucket(rule.perMinute));
            if (!bucket.tryConsume(1)) {
                log.warn("Rate limit atingido ({}) para o IP {}", rule, ip);
                reject(response, rule);
                return;
            }
        }
        chain.doFilter(request, response);
    }

    /** Qual limite se aplica (null = requisição sem limite). */
    static Rule ruleFor(String method, String path) {
        if (path == null) {
            return null;
        }
        boolean post = "POST".equalsIgnoreCase(method);
        if (post && path.equals("/entrar")) {
            return Rule.LOGIN;
        }
        if (post && path.equals("/cadastro")) {
            return Rule.REGISTER;
        }
        if (post && (path.equals("/esqueci-senha") || path.equals("/redefinir-senha"))) {
            return Rule.RESET;
        }
        if (path.startsWith("/webhook/")) {
            return Rule.WEBHOOK;
        }
        if (path.startsWith("/api/")) {
            boolean write = !"GET".equalsIgnoreCase(method) && !"HEAD".equalsIgnoreCase(method);
            return write ? Rule.API_WRITE : Rule.API_READ;
        }
        return null;
    }

    private static Bucket newBucket(int perMinute) {
        Bandwidth limit = Bandwidth.classic(perMinute, Refill.greedy(perMinute, Duration.ofMinutes(1)));
        return Bucket.builder().addLimit(limit).build();
    }

    private static void reject(HttpServletResponse response, Rule rule) throws IOException {
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setHeader("Retry-After", "60");
        if (rule.json) {
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"erro\":\"Muitas requisições. Aguarde 1 minuto.\"}");
        } else {
            response.setContentType("text/plain;charset=UTF-8");
            response.getWriter().write("Muitas tentativas. Aguarde 1 minuto e tente novamente.");
        }
    }
}
