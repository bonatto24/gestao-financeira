package com.gestaofinanceira.web;

import com.gestaofinanceira.api.ErroApi;
import com.gestaofinanceira.billing.AssinaturaService;
import com.gestaofinanceira.conta.AssinaturaStatus;
import com.gestaofinanceira.conta.Plano;
import com.gestaofinanceira.conta.Usuario;
import com.gestaofinanceira.conta.UsuarioService;
import com.gestaofinanceira.security.ClientIpResolver;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

/** Conta do usuário: plano, assinatura (Mercado Pago), senha e exclusão de dados. */
@Controller
public class ContaController {

    private final UsuarioService usuarios;
    private final AssinaturaService assinaturas;
    private final Clock clock;
    private final ClientIpResolver ips;

    public ContaController(UsuarioService usuarios, AssinaturaService assinaturas, Clock clock,
                           @Value("${app.security.trusted-proxy-hops:1}") int hops) {
        this.usuarios = usuarios;
        this.assinaturas = assinaturas;
        this.clock = clock;
        this.ips = new ClientIpResolver(hops);
    }

    @GetMapping("/conta")
    public String conta(@AuthenticationPrincipal Usuario u, Model m) {
        LocalDateTime agora = LocalDateTime.now(clock);
        Plano efetivo = u.planoEfetivo(agora);
        m.addAttribute("u", u);
        m.addAttribute("efetivo", efetivo);
        m.addAttribute("contratado", Plano.de(u.getPlano()));
        boolean assinaturaAtiva = AssinaturaStatus.valueOf(u.getAssinaturaStatus()) == AssinaturaStatus.ACTIVE;
        m.addAttribute("assinaturaAtiva", assinaturaAtiva);
        boolean emTeste = !u.isAdmin() && !assinaturaAtiva && u.getTesteAte() != null && u.getTesteAte().isAfter(agora);
        m.addAttribute("emTeste", emTeste);
        m.addAttribute("diasDeTeste", emTeste ? ChronoUnit.DAYS.between(agora, u.getTesteAte()) + 1 : 0);
        return "conta";
    }

    @PostMapping("/conta/assinar")
    public String assinar(@AuthenticationPrincipal Usuario u, @RequestParam String plano, HttpServletRequest req, RedirectAttributes ra) {
        try {
            String link = assinaturas.iniciar(u, Plano.de(plano), ips.resolve(req));
            return "redirect:" + link;
        } catch (ErroApi e) {
            ra.addFlashAttribute("erro", e.getMessage());
            return "redirect:/conta";
        }
    }

    @PostMapping("/conta/cancelar")
    public String cancelar(@AuthenticationPrincipal Usuario u, HttpServletRequest req, RedirectAttributes ra) {
        try {
            assinaturas.cancelar(u, ips.resolve(req));
            ra.addFlashAttribute("ok", "Assinatura cancelada. Você mantém os dados e volta ao plano Grátis.");
        } catch (ErroApi e) {
            ra.addFlashAttribute("erro", e.getMessage());
        }
        return "redirect:/conta";
    }

    @PostMapping("/conta/senha")
    public String senha(@AuthenticationPrincipal Usuario u, @RequestParam(defaultValue = "") String atual,
                        @RequestParam(defaultValue = "") String nova, HttpServletRequest req, RedirectAttributes ra) {
        try {
            usuarios.trocarSenha(u.getId(), atual, nova, ips.resolve(req));
            ra.addFlashAttribute("ok", "Senha alterada.");
        } catch (ErroApi e) {
            ra.addFlashAttribute("erro", e.getMessage());
        }
        return "redirect:/conta";
    }

    @PostMapping("/conta/excluir")
    public String excluir(@AuthenticationPrincipal Usuario u, @RequestParam(defaultValue = "") String senha,
                          HttpServletRequest req, HttpSession sessao, RedirectAttributes ra) {
        try {
            usuarios.excluirConta(u.getId(), senha, ips.resolve(req));
            sessao.invalidate();
            return "redirect:/?excluida";
        } catch (ErroApi e) {
            ra.addFlashAttribute("erro", e.getMessage());
            return "redirect:/conta";
        }
    }
}
