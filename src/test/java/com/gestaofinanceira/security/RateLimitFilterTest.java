package com.gestaofinanceira.security;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.*;

class RateLimitFilterTest {

    @Test
    void classificaAsRotas() {
        assertEquals(RateLimitFilter.Rule.LOGIN, RateLimitFilter.ruleFor("POST", "/entrar"));
        assertNull(RateLimitFilter.ruleFor("GET", "/entrar"));
        assertEquals(RateLimitFilter.Rule.REGISTER, RateLimitFilter.ruleFor("POST", "/cadastro"));
        assertEquals(RateLimitFilter.Rule.RESET, RateLimitFilter.ruleFor("POST", "/esqueci-senha"));
        assertEquals(RateLimitFilter.Rule.API_READ, RateLimitFilter.ruleFor("GET", "/api/estado"));
        assertEquals(RateLimitFilter.Rule.API_WRITE, RateLimitFilter.ruleFor("PUT", "/api/p/1/fixas/2"));
        assertEquals(RateLimitFilter.Rule.WEBHOOK, RateLimitFilter.ruleFor("POST", "/webhook/mp/subscription"));
        assertNull(RateLimitFilter.ruleFor("GET", "/precos"));
    }

    @Test
    void bloqueiaDepoisDoLimiteDeLogin() throws Exception {
        RateLimitFilter filtro = new RateLimitFilter(1);
        int ok = 0;
        MockHttpServletResponse ultima = null;
        for (int i = 0; i < 12; i++) {
            MockHttpServletRequest req = new MockHttpServletRequest("POST", "/entrar");
            req.setRemoteAddr("203.0.113.9");
            MockHttpServletResponse res = new MockHttpServletResponse();
            filtro.doFilter(req, res, new MockFilterChain());
            if (res.getStatus() == 200) {
                ok++;
            }
            ultima = res;
        }
        assertEquals(10, ok);
        assertEquals(429, ultima.getStatus());
        assertEquals("60", ultima.getHeader("Retry-After"));
    }

    @Test
    void limiteEPorIp() throws Exception {
        RateLimitFilter filtro = new RateLimitFilter(1);
        for (int i = 0; i < 10; i++) {
            MockHttpServletRequest req = new MockHttpServletRequest("POST", "/entrar");
            req.setRemoteAddr("198.51.100.1");
            filtro.doFilter(req, new MockHttpServletResponse(), new MockFilterChain());
        }
        MockHttpServletRequest outro = new MockHttpServletRequest("POST", "/entrar");
        outro.setRemoteAddr("198.51.100.2");
        MockHttpServletResponse res = new MockHttpServletResponse();
        filtro.doFilter(outro, res, new MockFilterChain());
        assertEquals(200, res.getStatus());
    }
}
