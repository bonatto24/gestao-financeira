package com.gestaofinanceira.config;

import com.gestaofinanceira.conta.UsuarioRepository;
import com.gestaofinanceira.security.PasswordPolicy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Em produção o app se recusa a subir com configuração insegura: chave de criptografia fraca,
 * URL base sem HTTPS, senha de administrador fraca (enquanto ainda não existe administrador) ou sem
 * segredo do webhook quando o Mercado Pago está ligado.
 */
@Component
@Profile("prod")
@Order(1)
public class ProductionConfigValidator implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(ProductionConfigValidator.class);

    private final UsuarioRepository usuarios;
    private final String encryptionKey;
    private final String baseUrl;
    private final String adminPassword;
    private final String mpToken;
    private final String webhookSecret;

    public ProductionConfigValidator(UsuarioRepository usuarios,
                                     @Value("${app.encryption.key:}") String encryptionKey,
                                     @Value("${app.base-url:}") String baseUrl,
                                     @Value("${app.admin.password:}") String adminPassword,
                                     @Value("${app.mercadopago.access-token:}") String mpToken,
                                     @Value("${app.webhook.mp.secret:}") String webhookSecret) {
        this.usuarios = usuarios;
        this.encryptionKey = encryptionKey;
        this.baseUrl = baseUrl;
        this.adminPassword = adminPassword;
        this.mpToken = mpToken;
        this.webhookSecret = webhookSecret;
    }

    @Override
    public void run(ApplicationArguments args) {
        List<String> erros = validar(usuarios.existsByPapel("ADMIN"));
        if (!erros.isEmpty()) {
            erros.forEach(e -> log.error("CONFIGURAÇÃO INSEGURA: {}", e));
            throw new IllegalStateException("A aplicação não sobe em produção com configuração insegura: "
                    + String.join(" | ", erros));
        }
        if (mpToken.startsWith("TEST-")) {
            log.warn("MP_ACCESS_TOKEN é de TESTE: nenhuma cobrança real será feita.");
        }
    }

    List<String> validar(boolean existeAdmin) {
        List<String> erros = new ArrayList<>();
        if (encryptionKey == null || encryptionKey.length() < 32 || encryptionKey.toLowerCase().contains("troque") || encryptionKey.startsWith("dev-only")) {
            erros.add("APP_ENCRYPTION_KEY ausente, padrão ou com menos de 32 caracteres (gere com: openssl rand -base64 32).");
        }
        if (baseUrl == null || !baseUrl.startsWith("https://") || baseUrl.contains("localhost") || baseUrl.endsWith("/")) {
            erros.add("APP_BASE_URL deve começar com https://, não conter localhost e não terminar com '/'.");
        }
        if (!existeAdmin) {
            Optional<String> erro = PasswordPolicy.validate(adminPassword, PasswordPolicy.MIN_LENGTH_ADMIN);
            if (erro.isPresent()) {
                erros.add("APP_ADMIN_PASSWORD (primeiro acesso do administrador): " + erro.get());
            }
        }
        boolean mpLigado = mpToken != null && !mpToken.isBlank();
        if (mpLigado && (webhookSecret == null || webhookSecret.isBlank())) {
            erros.add("MP_WEBHOOK_SECRET ausente com o Mercado Pago ligado: os webhooks seriam recusados.");
        }
        return erros;
    }
}
