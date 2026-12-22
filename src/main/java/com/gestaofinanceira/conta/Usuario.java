package com.gestaofinanceira.conta;

import com.gestaofinanceira.security.FieldCipher;
import jakarta.persistence.*;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** Conta de acesso. Cada conta é dona das próprias pessoas, lançamentos, investimentos e do mercado da casa. */
@Entity
@Table(name = "usuarios")
public class Usuario implements UserDetails, Serializable {

    private static final long serialVersionUID = 1L;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 60)
    private String login;

    @Column(name = "login_alt", unique = true, length = 60)
    private String loginAlt;

    @Column(unique = true, length = 160)
    private String email;

    @Column(nullable = false, length = 120)
    private String nome;

    @Column(name = "senha_hash", nullable = false, length = 100)
    private String senhaHash;

    @Column(nullable = false, length = 10)
    private String papel = "USER";

    @Column(nullable = false, length = 20)
    private String plano = "GRATIS";

    @Column(name = "assinatura_status", nullable = false, length = 20)
    private String assinaturaStatus = "NONE";

    @Column(name = "assinatura_ate")
    private LocalDateTime assinaturaAte;

    @Column(name = "teste_ate")
    private LocalDateTime testeAte;

    @Convert(converter = FieldCipher.class)
    @Column(name = "mp_preapproval_id", length = 400)
    private String mpPreapprovalId;

    @Column(name = "mp_plano_pendente", length = 20)
    private String mpPlanoPendente;

    @Column(nullable = false)
    private int ativo = 1;

    @Column(name = "email_verificado", nullable = false)
    private int emailVerificado = 0;

    @Column(name = "falhas_login", nullable = false)
    private int falhasLogin = 0;

    @Column(name = "bloqueado_ate")
    private LocalDateTime bloqueadoAte;

    @Column(name = "aceitou_termos_em")
    private LocalDateTime aceitouTermosEm;

    @Column(name = "token_reset", length = 100)
    private String tokenReset;

    @Column(name = "token_reset_ate")
    private LocalDateTime tokenResetAte;

    @Column(name = "criado_em", nullable = false)
    private LocalDateTime criadoEm = LocalDateTime.now();

    @Column(name = "ultimo_acesso")
    private LocalDateTime ultimoAcesso;

    // ------------------------------------------------------------ plano efetivo
    /** Plano que vale agora: administrador tem tudo; assinatura ativa vale; teste vale até acabar; senão, grátis. */
    public Plano planoEfetivo(LocalDateTime agora) {
        if (isAdmin()) {
            return Plano.FAMILIA;
        }
        AssinaturaStatus st = AssinaturaStatus.valueOf(assinaturaStatus);
        Plano contratado = Plano.de(plano);
        if (contratado.pago() && (st == AssinaturaStatus.ACTIVE || st == AssinaturaStatus.PAST_DUE)) {
            return contratado;
        }
        if (testeAte != null && testeAte.isAfter(agora)) {
            return Plano.PLUS;
        }
        return Plano.GRATIS;
    }

    public boolean isAdmin() {
        return "ADMIN".equals(papel);
    }

    // ------------------------------------------------------------ UserDetails
    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        List<GrantedAuthority> a = new ArrayList<>();
        a.add(new SimpleGrantedAuthority("ROLE_USER"));
        if (isAdmin()) {
            a.add(new SimpleGrantedAuthority("ROLE_ADMIN"));
        }
        return a;
    }

    @Override public String getPassword() { return senhaHash; }
    @Override public String getUsername() { return login; }
    @Override public boolean isAccountNonExpired() { return true; }
    @Override public boolean isAccountNonLocked() { return bloqueadoAte == null || bloqueadoAte.isBefore(LocalDateTime.now()); }
    @Override public boolean isCredentialsNonExpired() { return true; }
    @Override public boolean isEnabled() { return ativo == 1; }

    // ------------------------------------------------------------ acessores
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getLogin() { return login; }
    public void setLogin(String login) { this.login = login; }
    public String getLoginAlt() { return loginAlt; }
    public void setLoginAlt(String loginAlt) { this.loginAlt = loginAlt; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getNome() { return nome; }
    public void setNome(String nome) { this.nome = nome; }
    public String getSenhaHash() { return senhaHash; }
    public void setSenhaHash(String senhaHash) { this.senhaHash = senhaHash; }
    public String getPapel() { return papel; }
    public void setPapel(String papel) { this.papel = papel; }
    public String getPlano() { return plano; }
    public void setPlano(String plano) { this.plano = plano; }
    public String getAssinaturaStatus() { return assinaturaStatus; }
    public void setAssinaturaStatus(String assinaturaStatus) { this.assinaturaStatus = assinaturaStatus; }
    public LocalDateTime getAssinaturaAte() { return assinaturaAte; }
    public void setAssinaturaAte(LocalDateTime assinaturaAte) { this.assinaturaAte = assinaturaAte; }
    public LocalDateTime getTesteAte() { return testeAte; }
    public void setTesteAte(LocalDateTime testeAte) { this.testeAte = testeAte; }
    public String getMpPreapprovalId() { return mpPreapprovalId; }
    public void setMpPreapprovalId(String mpPreapprovalId) { this.mpPreapprovalId = mpPreapprovalId; }
    public String getMpPlanoPendente() { return mpPlanoPendente; }
    public void setMpPlanoPendente(String mpPlanoPendente) { this.mpPlanoPendente = mpPlanoPendente; }
    public int getAtivo() { return ativo; }
    public void setAtivo(int ativo) { this.ativo = ativo; }
    public int getEmailVerificado() { return emailVerificado; }
    public void setEmailVerificado(int emailVerificado) { this.emailVerificado = emailVerificado; }
    public int getFalhasLogin() { return falhasLogin; }
    public void setFalhasLogin(int falhasLogin) { this.falhasLogin = falhasLogin; }
    public LocalDateTime getBloqueadoAte() { return bloqueadoAte; }
    public void setBloqueadoAte(LocalDateTime bloqueadoAte) { this.bloqueadoAte = bloqueadoAte; }
    public LocalDateTime getAceitouTermosEm() { return aceitouTermosEm; }
    public void setAceitouTermosEm(LocalDateTime aceitouTermosEm) { this.aceitouTermosEm = aceitouTermosEm; }
    public String getTokenReset() { return tokenReset; }
    public void setTokenReset(String tokenReset) { this.tokenReset = tokenReset; }
    public LocalDateTime getTokenResetAte() { return tokenResetAte; }
    public void setTokenResetAte(LocalDateTime tokenResetAte) { this.tokenResetAte = tokenResetAte; }
    public LocalDateTime getCriadoEm() { return criadoEm; }
    public void setCriadoEm(LocalDateTime criadoEm) { this.criadoEm = criadoEm; }
    public LocalDateTime getUltimoAcesso() { return ultimoAcesso; }
    public void setUltimoAcesso(LocalDateTime ultimoAcesso) { this.ultimoAcesso = ultimoAcesso; }
}
