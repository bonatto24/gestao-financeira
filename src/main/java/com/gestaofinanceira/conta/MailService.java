package com.gestaofinanceira.conta;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

/** Envio de e-mails transacionais. Sem SMTP configurado (MAIL_HOST), apenas registra o aviso no log. */
@Service
public class MailService {

    private static final Logger log = LoggerFactory.getLogger(MailService.class);

    private final ObjectProvider<JavaMailSender> sender;
    private final String from;
    private final boolean logLinks;

    public MailService(ObjectProvider<JavaMailSender> sender,
                       @Value("${app.mail.from:nao-responda@localhost}") String from,
                       @Value("${app.mail.log-links:false}") boolean logLinks) {
        this.sender = sender;
        this.from = from;
        this.logLinks = logLinks;
    }

    public boolean configurado() {
        return sender.getIfAvailable() != null;
    }

    public void enviar(String para, String assunto, String texto) {
        JavaMailSender s = sender.getIfAvailable();
        if (s == null) {
            log.warn("SMTP não configurado: e-mail '{}' não enviado.", assunto);
            if (logLinks) {
                log.info("[dev] e-mail para {}: {}", para, texto);
            }
            return;
        }
        try {
            SimpleMailMessage m = new SimpleMailMessage();
            m.setFrom(from);
            m.setTo(para);
            m.setSubject(assunto);
            m.setText(texto);
            s.send(m);
        } catch (Exception e) {
            log.error("Falha ao enviar e-mail '{}': {}", assunto, e.getClass().getSimpleName());
        }
    }
}
