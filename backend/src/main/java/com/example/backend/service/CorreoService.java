package com.example.backend.service;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import lombok.extern.slf4j.Slf4j;

/**
 * Envío de correos electrónicos del sistema.
 *
 * El servidor SMTP se configura con las variables SPRING_MAIL_HOST,
 * SPRING_MAIL_PORT, SPRING_MAIL_USERNAME y SPRING_MAIL_PASSWORD, y el
 * remitente con APP_MAIL_REMITENTE. Si no hay SMTP configurado:
 * - en desarrollo el código se escribe en el log (para poder probar);
 * - en producción (perfil prod) solo se registra un error, nunca el código.
 */
@Service
@Slf4j
public class CorreoService {

    private final ObjectProvider<JavaMailSender> mailSenderProvider;

    // docker-compose puede pasar SPRING_MAIL_HOST vacío: se trata como "sin SMTP".
    @Value("${spring.mail.host:}")
    private String smtpHost;

    @Value("${app.mail.remitente:}")
    private String remitente;

    @Value("${app.mail.registrar-codigo-en-log:false}")
    private boolean registrarCodigoEnLog;

    public CorreoService(ObjectProvider<JavaMailSender> mailSenderProvider) {
        this.mailSenderProvider = mailSenderProvider;
    }

    /**
     * Se envía en segundo plano: la respuesta al usuario no espera al SMTP
     * y el tiempo de respuesta no revela si el correo está registrado.
     */
    @Async
    public void enviarCodigoRecuperacion(String correo, String codigo, int minutosVigencia) {
        JavaMailSender sender = (smtpHost == null || smtpHost.isBlank())
                ? null
                : mailSenderProvider.getIfAvailable();
        if (sender == null) {
            if (registrarCodigoEnLog) {
                log.warn("[DESARROLLO] SMTP no configurado. Código de recuperación para {}: {} (expira en {} min)",
                        correo, codigo, minutosVigencia);
            } else {
                log.error("SMTP no configurado (SPRING_MAIL_HOST): no se pudo enviar el código de recuperación a {}",
                        correo);
            }
            return;
        }

        SimpleMailMessage mensaje = new SimpleMailMessage();
        if (remitente != null && !remitente.isBlank()) {
            mensaje.setFrom(remitente);
        }
        mensaje.setTo(correo);
        mensaje.setSubject("UNBOARD - Código para restablecer tu contraseña");
        mensaje.setText("""
                Hola,

                Recibimos una solicitud para restablecer la contraseña de tu cuenta en UNBOARD.

                Tu código de verificación es: %s

                El código vence en %d minutos. Si no solicitaste este cambio, ignora este mensaje;
                tu contraseña seguirá siendo la misma.

                Fundación UNBOUND - Huehuetenango
                """.formatted(codigo, minutosVigencia));
        try {
            sender.send(mensaje);
            log.info("Código de recuperación enviado por correo a {}", correo);
        } catch (MailException e) {
            log.error("No se pudo enviar el código de recuperación a {}: {}", correo, e.getMessage());
        }
    }
}
