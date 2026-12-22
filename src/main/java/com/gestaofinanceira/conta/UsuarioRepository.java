package com.gestaofinanceira.conta;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface UsuarioRepository extends JpaRepository<Usuario, Long> {

    Optional<Usuario> findByLogin(String login);

    Optional<Usuario> findByLoginAlt(String loginAlt);

    Optional<Usuario> findByEmail(String email);

    Optional<Usuario> findByTokenReset(String tokenReset);

    boolean existsByPapel(String papel);
}
