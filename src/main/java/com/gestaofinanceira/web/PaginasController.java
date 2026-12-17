package com.gestaofinanceira.web;

import com.gestaofinanceira.api.ErroApi;
import com.gestaofinanceira.conta.Usuario;
import com.gestaofinanceira.conta.UsuarioService;
import com.gestaofinanceira.security.ClientIpResolver;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** Páginas públicas (divulgação, preços, termos), cadastro, entrada, recuperação de senha e a casca do app. */
@Controller
public class PaginasController {

    private final UsuarioService usuarios;
    private final ClientIpResolver ips;

    public PaginasController(UsuarioService usuarios, @Value("${app.security.trusted-proxy-hops:1}") int hops) {
        this.usuarios = usuarios;
        this.ips = new ClientIpResolver(hops);
    }

    @GetMapping("/")
    public String inicio(@AuthenticationPrincipal Usuario u, Model m) {
        m.addAttribute("logado", u != null);
        return "landing";
    }

    @GetMapping("/precos")
    public String precos(@AuthenticationPrincipal Usuario u, Model m) {
        m.addAttribute("logado", u != null);
        return "precos";
    }

    @GetMapping("/termos")
    public String termos() {
        return "termos";
    }

    @GetMapping("/privacidade")
    public String privacidade() {
        return "privacidade";
    }

    @GetMapping("/entrar")
    public String entrar(@AuthenticationPrincipal Usuario u) {
        return u != null ? "redirect:/app" : "entrar";
    }

    @GetMapping("/app")
    public String app(@AuthenticationPrincipal Usuario u, Model m) {
        m.addAttribute("usuarioNome", u.getNome());
        return "app";
    }

    // ------------------------------------------------------------ cadastro
    @GetMapping("/cadastro")
    public String cadastro(@AuthenticationPrincipal Usuario u) {
        return u != null ? "redirect:/app" : "cadastro";
    }

    @PostMapping("/cadastro")
    public String cadastrar(@RequestParam(defaultValue = "") String nome,
                            @RequestParam(defaultValue = "") String email,
                            @RequestParam(defaultValue = "") String senha,
                            @RequestParam(required = false) String aceito,
                            @RequestParam(name = "website", defaultValue = "") String armadilha,
                            HttpServletRequest req, Model m) {
        if (!armadilha.isBlank()) {
            return "redirect:/entrar?criada";   // robô que preencheu o campo escondido: finge que deu certo, não cria nada
        }
        try {
            usuarios.registrar(nome, email, senha, aceito != null, ips.resolve(req));
            return "redirect:/entrar?criada";
        } catch (ErroApi e) {
            m.addAttribute("erro", e.getMessage());
            m.addAttribute("nome", nome);
            m.addAttribute("email", email);
            return "cadastro";
        }
    }

    // ------------------------------------------------------------ recuperação de senha
    @GetMapping("/esqueci-senha")
    public String esqueci() {
        return "esqueci-senha";
    }

    @PostMapping("/esqueci-senha")
    public String solicitar(@RequestParam(defaultValue = "") String email, HttpServletRequest req, Model m) {
        usuarios.solicitarReset(email, ips.resolve(req));
        m.addAttribute("enviado", true);   // mesma resposta exista a conta ou não
        return "esqueci-senha";
    }

    @GetMapping("/redefinir-senha")
    public String redefinir(@RequestParam(defaultValue = "") String token, Model m) {
        m.addAttribute("token", token);
        m.addAttribute("valido", usuarios.tokenValido(token));
        return "redefinir-senha";
    }

    @PostMapping("/redefinir-senha")
    public String aplicarRedefinicao(@RequestParam(defaultValue = "") String token,
                                     @RequestParam(defaultValue = "") String senha,
                                     HttpServletRequest req, Model m) {
        try {
            usuarios.redefinirSenha(token, senha, ips.resolve(req));
            return "redirect:/entrar?redefinida";
        } catch (ErroApi e) {
            m.addAttribute("token", token);
            m.addAttribute("valido", usuarios.tokenValido(token));
            m.addAttribute("erro", e.getMessage());
            return "redefinir-senha";
        }
    }
}
