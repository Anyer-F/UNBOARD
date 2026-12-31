package com.example.backend.config;

import java.time.LocalDateTime;

import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import com.example.backend.entity.CodigoAcceso;
import com.example.backend.entity.Usuario;
import com.example.backend.repository.CodigoAccesoRepository;
import com.example.backend.repository.CoordinadorRepository;
import com.example.backend.repository.RolRepository;
import com.example.backend.repository.UsuarioRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Datos de demostración para desarrollo y pruebas: el administrador
 * admin@unbound.org y el código de acceso CHIANTLA-26.
 *
 * NUNCA se ejecuta con el perfil "prod" (SPRING_PROFILES_ACTIVE=prod).
 */
@Component
@Profile("!prod")
@Order(2)
@RequiredArgsConstructor
@Slf4j
public class DatosDemoInitializer implements CommandLineRunner {

    private static final String CODIGO_DEMO = "CHIANTLA-26";

    private final RolRepository rolRepository;
    private final UsuarioRepository usuarioRepository;
    private final CoordinadorRepository coordinadorRepository;
    private final CodigoAccesoRepository codigoAccesoRepository;
    private final PasswordEncoder passwordEncoder;

    @Override
    public void run(String... args) {
        log.warn("Cargando datos de DEMOSTRACIÓN (perfil distinto de prod). No usar en producción.");

        if (!usuarioRepository.existsByCorreo(DataInitializer.ADMIN_DEMO_CORREO)) {
            rolRepository.findByNombre("Administrador").ifPresent(rolAdmin -> {
                usuarioRepository.save(Usuario.builder()
                        .nombre("Administrador UNBOUND")
                        .correo(DataInitializer.ADMIN_DEMO_CORREO)
                        .password(passwordEncoder.encode(DataInitializer.ADMIN_DEMO_PASSWORD))
                        .rol(rolAdmin)
                        .build());
                log.info("Administrador de demostración creado: {}", DataInitializer.ADMIN_DEMO_CORREO);
            });
        }

        if (codigoAccesoRepository.findByCodigo(CODIGO_DEMO).isEmpty()) {
            usuarioRepository.findByCorreo("carlos.mendez@unbound.org")
                    .flatMap(u -> coordinadorRepository.findByUsuarioId(u.getId()))
                    .filter(coord -> coord.getComunidad() != null)
                    .ifPresent(coord -> {
                        codigoAccesoRepository.save(CodigoAcceso.builder()
                                .codigo(CODIGO_DEMO)
                                .comunidad(coord.getComunidad())
                                .coordinador(coord)
                                .activo(true)
                                .fechaCreacion(LocalDateTime.now())
                                .fechaExpiracion(LocalDateTime.now().plusMonths(6))
                                .maxUsos(50)
                                .usos(0)
                                .descripcion("Código de acceso de prueba")
                                .build());
                        log.info("Código de acceso de demostración creado: {} (comunidad ID {})",
                                CODIGO_DEMO, coord.getComunidad().getId());
                    });
        }
    }
}
