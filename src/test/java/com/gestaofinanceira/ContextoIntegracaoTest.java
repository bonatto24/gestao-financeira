package com.gestaofinanceira;

import com.gestaofinanceira.conta.Usuario;
import com.gestaofinanceira.conta.UsuarioService;
import com.gestaofinanceira.fin.Db;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.*;

/** Sobe o contexto inteiro com H2 em modo PostgreSQL, roda o Flyway e confere o administrador. */
@SpringBootTest
@ActiveProfiles("test")
class ContextoIntegracaoTest {

    @Autowired UsuarioService usuarios;
    @Autowired Db db;

    @Test
    void migracoesRodaramEAdminFoiCriadoComLoginEAlias() {
        assertEquals(0, db.count("SELECT COUNT(*) FROM pessoas WHERE conta_id = -1"));
        Usuario porLogin = usuarios.buscar("pedro.bonatto").orElseThrow();
        Usuario porAlias = usuarios.buscar("ADMIN").orElseThrow();
        assertEquals(porLogin.getId(), porAlias.getId());
        assertTrue(porLogin.isAdmin());
        assertNotEquals("SenhaForte2026Teste", porLogin.getSenhaHash());
        assertTrue(porLogin.getSenhaHash().startsWith("$2"));
    }
}
