package com.gestaofinanceira;

import com.gestaofinanceira.conta.Usuario;
import com.gestaofinanceira.conta.UsuarioService;
import com.gestaofinanceira.fin.Db;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicInteger;

/** Cria contas de teste (dados sintéticos) sem passar pelo login, para não gastar o limite de requisições por IP. */
@Component
public class TestesSuporte {

    private static final AtomicInteger SEQ = new AtomicInteger();

    public static final String SENHA = "SenhaMuitoForte#2026";

    private final UsuarioService usuarios;
    private final Db db;

    public TestesSuporte(UsuarioService usuarios, Db db) {
        this.usuarios = usuarios;
        this.db = db;
    }

    /** Conta no plano grátis (o teste de 14 dias do cadastro é encerrado). */
    public Usuario contaGratis() {
        Usuario u = usuarios.registrar("Conta Teste", "teste" + SEQ.incrementAndGet() + "@exemplo.test", SENHA, true, "127.0.0.1");
        db.exec("UPDATE usuarios SET teste_ate=NULL WHERE id=?", u.getId());
        return usuarios.buscar(u.getLogin()).orElseThrow();
    }

    /** Conta recém-cadastrada, ainda dentro do teste de 14 dias (plano Plus). */
    public Usuario contaEmTeste() {
        Usuario u = usuarios.registrar("Conta Teste", "teste" + SEQ.incrementAndGet() + "@exemplo.test", SENHA, true, "127.0.0.1");
        return usuarios.buscar(u.getLogin()).orElseThrow();
    }

    public long primeiraPessoa(Usuario u) {
        return ((Number) db.val("SELECT MIN(id) FROM pessoas WHERE conta_id=?", u.getId())).longValue();
    }

    public Usuario recarregar(Usuario u) {
        return usuarios.buscar(u.getLogin()).orElseThrow();
    }
}
