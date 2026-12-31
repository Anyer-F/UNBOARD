package com.example.backend.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.Optional;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.example.backend.entity.CodigoRecuperacion;
import com.example.backend.repository.CodigoRecuperacionRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Códigos de recuperación de contraseña.
 *
 * - Se guardan en la base de datos (sobreviven a reinicios y a varias
 *   instancias del backend), solo como hash SHA-256.
 * - Expiran a los 10 minutos y se invalidan tras 5 intentos fallidos.
 * - No se genera un código nuevo si se pidió uno hace menos de 60 segundos.
 * - El código se envía al usuario por correo electrónico (CorreoService).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PasswordResetService {

    static final int EXPIRACION_MINUTOS = 10;
    static final int MAX_INTENTOS = 5;
    static final int ESPERA_ENTRE_SOLICITUDES_SEGUNDOS = 60;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final CodigoRecuperacionRepository codigoRepository;
    private final CorreoService correoService;

    /**
     * Genera un código de 6 dígitos, lo guarda (hash) y lo envía por correo.
     */
    @Transactional
    public void generarYEnviarCodigo(String correo) {
        String correoNorm = normalizar(correo);
        LocalDateTime ahora = LocalDateTime.now();

        Optional<CodigoRecuperacion> ultimo =
                codigoRepository.findFirstByCorreoOrderByFechaCreacionDesc(correoNorm);
        if (ultimo.isPresent() && ultimo.get().getFechaCreacion()
                .isAfter(ahora.minusSeconds(ESPERA_ENTRE_SOLICITUDES_SEGUNDOS))) {
            log.info("Solicitud de recuperación repetida en menos de {} s para {}; se ignora",
                    ESPERA_ENTRE_SOLICITUDES_SEGUNDOS, correoNorm);
            return;
        }

        // Un solo código vigente por correo
        codigoRepository.eliminarPorCorreo(correoNorm);

        String codigo = String.format("%06d", RANDOM.nextInt(1_000_000));
        codigoRepository.save(CodigoRecuperacion.builder()
                .correo(correoNorm)
                .codigoHash(hash(codigo))
                .fechaCreacion(ahora)
                .expiracion(ahora.plusMinutes(EXPIRACION_MINUTOS))
                .intentos(0)
                .build());

        correoService.enviarCodigoRecuperacion(correoNorm, codigo, EXPIRACION_MINUTOS);
    }

    /**
     * Valida que exista un código vigente y coincidente para el correo.
     * Corre en su propia transacción para que el intento fallido quede
     * registrado aunque quien llama lance una excepción después.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean validarCodigo(String correo, String codigo) {
        if (correo == null || codigo == null) {
            return false;
        }
        Optional<CodigoRecuperacion> opt =
                codigoRepository.findFirstByCorreoOrderByFechaCreacionDesc(normalizar(correo));
        if (opt.isEmpty()) {
            return false;
        }
        CodigoRecuperacion registro = opt.get();
        if (LocalDateTime.now().isAfter(registro.getExpiracion())
                || registro.getIntentos() >= MAX_INTENTOS) {
            return false;
        }
        boolean coincide = MessageDigest.isEqual(
                registro.getCodigoHash().getBytes(StandardCharsets.UTF_8),
                hash(codigo.trim()).getBytes(StandardCharsets.UTF_8));
        if (!coincide) {
            registro.setIntentos(registro.getIntentos() + 1);
            codigoRepository.save(registro);
            if (registro.getIntentos() >= MAX_INTENTOS) {
                log.warn("Código de recuperación de {} bloqueado tras {} intentos fallidos",
                        registro.getCorreo(), MAX_INTENTOS);
            }
        }
        return coincide;
    }

    /**
     * Elimina el código una vez utilizado.
     */
    @Transactional
    public void invalidarCodigo(String correo) {
        codigoRepository.eliminarPorCorreo(normalizar(correo));
    }

    /**
     * Limpieza periódica de códigos vencidos.
     */
    @Scheduled(fixedRate = 3_600_000, initialDelay = 60_000)
    @Transactional
    public void limpiarExpirados() {
        int eliminados = codigoRepository.eliminarExpiradosAntesDe(LocalDateTime.now());
        if (eliminados > 0) {
            log.debug("Códigos de recuperación vencidos eliminados: {}", eliminados);
        }
    }

    private static String normalizar(String correo) {
        return correo.trim().toLowerCase();
    }

    static String hash(String codigo) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(codigo.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 no disponible", e);
        }
    }
}
