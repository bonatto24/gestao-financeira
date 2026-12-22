package com.gestaofinanceira.config;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Clock;
import java.time.ZoneId;
import java.util.TimeZone;

@Configuration
public class AppConfig {

    private static final Logger LOG = LoggerFactory.getLogger(AppConfig.class);

    @Value("${app.zone:America/Sao_Paulo}")
    private String zona;

    /**
     * Fuso padrão da JVM = fuso do app. O relógio do app (Clock) já usa {@code app.zone}, mas campos como o bloqueio de
     * login são comparados com {@code LocalDateTime.now()}; com fusos diferentes o bloqueio expirava na hora (achado pelos testes).
     */
    @PostConstruct
    void fixarFusoPadrao() {
        TimeZone.setDefault(TimeZone.getTimeZone(ZoneId.of(zona)));
        LOG.info("Fuso padrão da aplicação: {}", zona);
    }


    /** Relógio único do app (fuso de Brasília por padrão): "hoje" e "mês atual" saem daqui. */
    @Bean
    public Clock clock(@Value("${app.zone:America/Sao_Paulo}") String zone) {
        return Clock.system(ZoneId.of(zone));
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }
}
