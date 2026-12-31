package com.example.backend.config;

import java.security.SecureRandom;
import java.util.Base64;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import com.example.backend.entity.Apadrinado;
import com.example.backend.entity.Comunidad;
import com.example.backend.entity.Coordinador;
import com.example.backend.entity.Rol;
import com.example.backend.entity.Usuario;
import com.example.backend.repository.ApadrinadoRepository;
import com.example.backend.repository.ComunidadRepository;
import com.example.backend.repository.CoordinadorRepository;
import com.example.backend.repository.RolRepository;
import com.example.backend.repository.UsuarioRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Datos base que el sistema necesita en cualquier entorno: roles,
 * comunidades, módulo inicial y el usuario Administrador.
 *
 * El Administrador se crea a partir de APP_ADMIN_CORREO / APP_ADMIN_PASSWORD.
 * Los datos de prueba (cuentas y códigos de demostración) están en
 * {@link DatosDemoInitializer} y NO se cargan con el perfil "prod".
 */
@Component
@Order(1)
@RequiredArgsConstructor
@Slf4j
public class DataInitializer implements CommandLineRunner {

    /** Cuenta de administrador de demostración (solo desarrollo). */
    static final String ADMIN_DEMO_CORREO = "admin@unbound.org";
    static final String ADMIN_DEMO_PASSWORD = "admin123";
    private static final int MIN_LONGITUD_PASSWORD_ADMIN = 12;

    private final RolRepository rolRepository;
    private final ComunidadRepository comunidadRepository;
    private final UsuarioRepository usuarioRepository;
    private final CoordinadorRepository coordinadorRepository;
    private final ApadrinadoRepository apadrinadoRepository;
    private final PasswordEncoder passwordEncoder;
    private final com.example.backend.service.ModuloService moduloService;
    private final Environment environment;

    @Value("${app.admin.correo:}")
    private String adminCorreo;

    @Value("${app.admin.password:}")
    private String adminPassword;

    @Value("${app.admin.nombre:Administrador UNBOUND}")
    private String adminNombre;

    @Override
    public void run(String... args) {
        log.info("Inicializando datos base del sistema UNBOUND...");

        // 1. Roles
        Rol rolAdmin = obtenerOCrearRol("Administrador");
        Rol rolCoord = obtenerOCrearRol("Coordinador");
        Rol rolApad = obtenerOCrearRol("Apadrinado");

        // 2. Comunidades de Huehuetenango
        Comunidad chiantla = obtenerOCrearComunidad("Chiantla", "Chiantla", "Huehuetenango");
        Comunidad barillas = obtenerOCrearComunidad("Santa Cruz Barillas", "Barillas", "Huehuetenango");
        Comunidad sanPedro = obtenerOCrearComunidad("San Pedro Necta", "San Pedro Necta", "Huehuetenango");
        Comunidad aguacatan = obtenerOCrearComunidad("Aguacatán", "Aguacatán", "Huehuetenango");

        // 3. Migrar a BCrypt cualquier contraseña almacenada en texto plano
        migrarContrasenasTextoPlano();

        // 4. Usuario Administrador (desde variables de entorno)
        asegurarAdministrador(rolAdmin);

        // 5. Vincular comunidad por defecto a coordinadores sin comunidad
        coordinadorRepository.findAll().forEach(coord -> {
            if (coord.getComunidad() == null) {
                coord.setComunidad(chiantla);
                coordinadorRepository.save(coord);
                log.info("Coordinador ID {} vinculado a comunidad Chiantla", coord.getId());
            }
        });

        // 6. Vincular comunidad por defecto a apadrinados sin comunidad
        apadrinadoRepository.findAll().forEach(apad -> {
            if (apad.getComunidad() == null) {
                apad.setComunidad(chiantla);
                apadrinadoRepository.save(apad);
                log.info("Apadrinado ID {} vinculado a comunidad Chiantla", apad.getId());
            }
        });

        // 7. Toda comunidad tiene al menos su Módulo 1
        comunidadRepository.findAll().forEach(moduloService::asegurarModuloInicial);

        log.info("Inicialización de datos base finalizada con éxito.");
    }

    /**
     * Migra a BCrypt todas las contraseñas que no estén codificadas.
     * Si un usuario no tiene contraseña se le asigna una aleatoria: deberá
     * usar "¿Olvidaste tu contraseña?" para definir la suya.
     */
    private void migrarContrasenasTextoPlano() {
        usuarioRepository.findAll().forEach(u -> {
            String actual = u.getPassword();
            if (actual == null || !esBcrypt(actual)) {
                String plana = (actual != null && !actual.isBlank()) ? actual : passwordAleatoria();
                u.setPassword(passwordEncoder.encode(plana));
                usuarioRepository.save(u);
                log.info("Contraseña migrada a BCrypt para el usuario: {}", u.getCorreo());
            }
        });
    }

    /**
     * - Si APP_ADMIN_CORREO / APP_ADMIN_PASSWORD están definidas y ese usuario no
     *   existe, lo crea. Si existe y todavía tiene la contraseña de demostración,
     *   la reemplaza por APP_ADMIN_PASSWORD.
     * - En producción no arranca si no hay ningún Administrador, o si la cuenta
     *   de demostración admin@unbound.org conserva la contraseña "admin123".
     */
    private void asegurarAdministrador(Rol rolAdmin) {
        boolean prod = environment.acceptsProfiles(Profiles.of("prod"));
        boolean configurado = adminCorreo != null && !adminCorreo.isBlank()
                && adminPassword != null && !adminPassword.isBlank();

        if (configurado) {
            if (adminPassword.length() < MIN_LONGITUD_PASSWORD_ADMIN) {
                throw new IllegalStateException("APP_ADMIN_PASSWORD debe tener al menos "
                        + MIN_LONGITUD_PASSWORD_ADMIN + " caracteres.");
            }
            String correo = adminCorreo.trim().toLowerCase();
            usuarioRepository.findByCorreo(correo).ifPresentOrElse(u -> {
                if (passwordEncoder.matches(ADMIN_DEMO_PASSWORD, u.getPassword())) {
                    u.setPassword(passwordEncoder.encode(adminPassword));
                    usuarioRepository.save(u);
                    log.warn("Se reemplazó la contraseña de demostración del administrador {}", correo);
                }
            }, () -> {
                usuarioRepository.save(Usuario.builder()
                        .nombre(adminNombre)
                        .correo(correo)
                        .password(passwordEncoder.encode(adminPassword))
                        .rol(rolAdmin)
                        .build());
                log.info("Usuario Administrador creado: {}", correo);
            });
        }

        if (!prod) {
            return;
        }

        boolean hayAdmin = usuarioRepository.findAll().stream()
                .anyMatch(u -> u.getRol() != null && "Administrador".equalsIgnoreCase(u.getRol().getNombre()));
        if (!hayAdmin) {
            throw new IllegalStateException("No existe ningún usuario Administrador. "
                    + "Define APP_ADMIN_CORREO y APP_ADMIN_PASSWORD para crearlo.");
        }
        usuarioRepository.findByCorreo(ADMIN_DEMO_CORREO).ifPresent(u -> {
            if (passwordEncoder.matches(ADMIN_DEMO_PASSWORD, u.getPassword())) {
                throw new IllegalStateException("La cuenta " + ADMIN_DEMO_CORREO
                        + " conserva la contraseña de demostración. Cámbiala desde la app, "
                        + "o define APP_ADMIN_CORREO=" + ADMIN_DEMO_CORREO
                        + " y APP_ADMIN_PASSWORD para reemplazarla al arrancar.");
            }
        });
    }

    private static boolean esBcrypt(String hash) {
        return hash.startsWith("$2a$") || hash.startsWith("$2b$") || hash.startsWith("$2y$");
    }

    private static String passwordAleatoria() {
        byte[] bytes = new byte[24];
        new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private Rol obtenerOCrearRol(String nombre) {
        return rolRepository.findByNombre(nombre)
                .orElseGet(() -> {
                    Rol rol = new Rol();
                    rol.setNombre(nombre);
                    return rolRepository.save(rol);
                });
    }

    private Comunidad obtenerOCrearComunidad(String nombre, String municipio, String departamento) {
        return comunidadRepository.findAll().stream()
                .filter(c -> c.getNombre() != null && c.getNombre().equalsIgnoreCase(nombre))
                .findFirst()
                .orElseGet(() -> {
                    Comunidad c = Comunidad.builder()
                            .nombre(nombre)
                            .municipio(municipio)
                            .departamento(departamento)
                            .build();
                    return comunidadRepository.save(c);
                });
    }
}
