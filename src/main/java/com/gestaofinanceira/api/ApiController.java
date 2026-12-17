package com.gestaofinanceira.api;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gestaofinanceira.conta.Plano;
import com.gestaofinanceira.conta.Usuario;
import com.gestaofinanceira.fin.Db;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Porta única da API JSON ({@code /api/**}). A autenticação, o CSRF e o limite de requisições já foram resolvidos pelos filtros
 * de segurança; aqui só montamos a chamada ({@link Req}) com a conta do usuário logado e devolvemos o resultado como JSON.
 */
@RestController
public class ApiController {

    private static final Logger LOG = LoggerFactory.getLogger(ApiController.class);
    private static final int MAX_CORPO = 5 * 1024 * 1024;

    private final ApiService servico;
    private final Db db;
    private final ObjectMapper json;
    private final Clock clock;

    public ApiController(ApiService servico, Db db, ObjectMapper json, Clock clock) {
        this.servico = servico;
        this.db = db;
        this.json = json;
        this.clock = clock;
    }

    @RequestMapping("/api/**")
    public ResponseEntity<?> tratar(HttpServletRequest request, @AuthenticationPrincipal Usuario usuario) throws IOException {
        if (usuario == null) {
            return erro(HttpStatus.UNAUTHORIZED, "Faça login para continuar.");
        }
        byte[] bruto;
        try (InputStream in = request.getInputStream()) {
            bruto = in.readNBytes(MAX_CORPO + 1);
        }
        if (bruto.length > MAX_CORPO) {
            return erro(HttpStatus.PAYLOAD_TOO_LARGE, "Corpo da requisição grande demais.");
        }
        Map<String, Object> corpo = null;
        if (bruto.length > 0) {
            try {
                corpo = json.readValue(bruto, new TypeReference<Map<String, Object>>() { });
            } catch (IOException e) {
                corpo = null;   // Rotas recusa com "Corpo inválido"
            }
        }
        Map<String, String> query = new LinkedHashMap<>();
        request.getParameterMap().forEach((k, v) -> {
            if (v.length > 0) {
                query.put(k, v[0]);
            }
        });
        Plano plano = usuario.planoEfetivo(LocalDateTime.now(clock));
        Req req = new Req(db, usuario.getId(), plano, request.getMethod(), request.getRequestURI(), query, corpo, bruto);
        try {
            Object resultado = servico.executar(req);
            if (resultado instanceof Arquivo a) {
                return ResponseEntity.ok()
                        .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + a.nome().replaceAll("[^A-Za-z0-9._-]", "_") + "\"")
                        .contentType(MediaType.parseMediaType(a.tipo()))
                        .body(a.dados());
            }
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(resultado);
        } catch (ErroApi e) {
            return erro(HttpStatus.valueOf(e.status()), e.getMessage());
        } catch (DataIntegrityViolationException e) {
            LOG.warn("Violação de integridade em {} {}: {}", request.getMethod(), request.getRequestURI(), e.getMostSpecificCause().getMessage());
            return erro(HttpStatus.CONFLICT, "Os dados informados entram em conflito com algo que já existe ou estão fora do tamanho permitido.");
        } catch (Exception e) {
            LOG.error("Erro inesperado em {} {}", request.getMethod(), request.getRequestURI(), e);
            return erro(HttpStatus.INTERNAL_SERVER_ERROR, "Erro interno. Tente novamente; se continuar, avise o suporte.");
        }
    }

    private static ResponseEntity<Map<String, String>> erro(HttpStatus status, String mensagem) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(Map.of("erro", mensagem));
    }
}
