package com.gestaofinanceira.web;

import com.gestaofinanceira.api.ErroApi;
import com.gestaofinanceira.conta.Plano;
import com.gestaofinanceira.conta.Usuario;
import com.gestaofinanceira.conta.UsuarioService;
import com.gestaofinanceira.fin.Db;
import com.gestaofinanceira.security.ClientIpResolver;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Área do administrador (ROLE_ADMIN, exigido na cadeia de segurança): visão das contas e ajustes pontuais. */
@Controller
public class AdminController {

    private final UsuarioService usuarios;
    private final Db db;
    private final Clock clock;
    private final ClientIpResolver ips;

    public AdminController(UsuarioService usuarios, Db db, Clock clock, @Value("${app.security.trusted-proxy-hops:1}") int hops) {
        this.usuarios = usuarios;
        this.db = db;
        this.clock = clock;
        this.ips = new ClientIpResolver(hops);
    }

    @GetMapping("/admin")
    public String painel(Model m) {
        LocalDateTime agora = LocalDateTime.now(clock);
        List<Map<String, Object>> linhas = new ArrayList<>();
        int pagas = 0;
        for (Usuario u : usuarios.listarTodos()) {
            Plano efetivo = u.planoEfetivo(agora);
            if (!u.isAdmin() && "ACTIVE".equals(u.getAssinaturaStatus())) {
                pagas++;
            }
            Map<String, Object> l = new LinkedHashMap<>();
            l.put("id", u.getId());
            l.put("nome", u.getNome());
            l.put("login", u.getLogin());
            l.put("email", u.getEmail());
            l.put("admin", u.isAdmin());
            l.put("ativo", u.getAtivo() == 1);
            l.put("efetivo", efetivo.rotulo());
            l.put("status", u.getAssinaturaStatus());
            l.put("testeAte", u.getTesteAte());
            l.put("criadoEm", u.getCriadoEm());
            l.put("ultimoAcesso", u.getUltimoAcesso());
            l.put("pessoas", db.count("SELECT COUNT(*) FROM pessoas WHERE conta_id=?", u.getId()));
            linhas.add(l);
        }
        m.addAttribute("contas", linhas);
        m.addAttribute("total", linhas.size());
        m.addAttribute("pagas", pagas);
        m.addAttribute("auditoria", db.rows("SELECT ator, acao, entidade_id, detalhe, ip, criado_em FROM auditoria ORDER BY id DESC LIMIT 30"));
        return "admin";
    }

    @PostMapping("/admin/contas/{id}/teste")
    public String teste(@PathVariable long id, @RequestParam int dias, @AuthenticationPrincipal Usuario admin,
                        HttpServletRequest req, RedirectAttributes ra) {
        try {
            usuarios.estenderTeste(id, dias, admin.getLogin(), ips.resolve(req));
            ra.addFlashAttribute("ok", "Teste estendido em " + dias + " dias.");
        } catch (ErroApi e) {
            ra.addFlashAttribute("erro", e.getMessage());
        }
        return "redirect:/admin";
    }

    @PostMapping("/admin/contas/{id}/ativo")
    public String ativo(@PathVariable long id, @RequestParam boolean ativo, @AuthenticationPrincipal Usuario admin,
                        HttpServletRequest req, RedirectAttributes ra) {
        try {
            usuarios.definirAtivo(id, ativo, admin.getLogin(), ips.resolve(req));
            ra.addFlashAttribute("ok", ativo ? "Conta ativada." : "Conta desativada.");
        } catch (ErroApi e) {
            ra.addFlashAttribute("erro", e.getMessage());
        }
        return "redirect:/admin";
    }
}
