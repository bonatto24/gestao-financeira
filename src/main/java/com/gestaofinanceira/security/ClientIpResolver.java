package com.gestaofinanceira.security;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Descobre o IP do cliente para o rate limit e a auditoria.
 *
 * O primeiro valor de X-Forwarded-For é o que o próprio cliente consegue forjar; o proxy da
 * hospedagem ACRESCENTA o IP real ao fim da lista. Por isso contamos da direita para a esquerda,
 * pulando apenas os proxies confiáveis (Railway = 1; Railway atrás do Cloudflare = 2).
 */
public final class ClientIpResolver {

    private static final int MAX_IP_LENGTH = 64;

    private final int trustedProxyHops;

    public ClientIpResolver(int trustedProxyHops) {
        this.trustedProxyHops = Math.max(trustedProxyHops, 0);
    }

    public String resolve(HttpServletRequest request) {
        return resolve(request.getHeader("X-Forwarded-For"), request.getRemoteAddr());
    }

    /** Versão pura (sem servlet), usada nos testes. */
    public String resolve(String xForwardedFor, String remoteAddr) {
        String fallback = remoteAddr == null || remoteAddr.isBlank() ? "unknown" : remoteAddr.trim();
        if (trustedProxyHops == 0 || xForwardedFor == null || xForwardedFor.isBlank()) {
            return limit(fallback);
        }
        String[] parts = xForwardedFor.split(",");
        int index = Math.max(parts.length - trustedProxyHops, 0);
        String candidate = parts[index].trim();
        return candidate.isEmpty() ? limit(fallback) : limit(candidate);
    }

    private static String limit(String value) {
        return value.length() > MAX_IP_LENGTH ? value.substring(0, MAX_IP_LENGTH) : value;
    }
}
