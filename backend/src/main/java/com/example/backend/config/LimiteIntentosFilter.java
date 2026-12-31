package com.example.backend.config;

import java.io.IOException;
import java.net.InetAddress;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Limita los intentos contra los endpoints públicos de autenticación
 * (login, registro y recuperación de contraseña) para frenar ataques de
 * fuerza bruta y el envío masivo de correos.
 *
 * Ventana fija por IP y endpoint: como máximo {@code app.limite-intentos.maximo}
 * peticiones cada {@code app.limite-intentos.ventana-segundos}. Al superarlo
 * responde 429 con la cabecera Retry-After.
 *
 * La IP se toma de X-Forwarded-For solo si la petición viene de una
 * dirección privada o local (nginx dentro de la red de Docker); si llega
 * directo desde Internet esa cabecera se ignora, porque cualquiera podría
 * falsificarla para saltarse el límite.
 *
 * El contador vive en memoria: vale para una sola instancia del backend.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class LimiteIntentosFilter extends OncePerRequestFilter {

    private static final Set<String> RUTAS_LIMITADAS = Set.of(
            "/api/auth/login",
            "/api/auth/register",
            "/api/auth/recuperar-password",
            "/api/auth/verificar-codigo",
            "/api/auth/restablecer-password");

    private final int maximo;
    private final long ventanaMs;
    private final Map<String, Ventana> ventanas = new ConcurrentHashMap<>();
    private volatile long ultimaLimpieza = System.currentTimeMillis();

    public LimiteIntentosFilter(
            @Value("${app.limite-intentos.maximo:20}") int maximo,
            @Value("${app.limite-intentos.ventana-segundos:60}") long ventanaSegundos) {
        this.maximo = maximo;
        this.ventanaMs = ventanaSegundos * 1000;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return maximo <= 0
                || !HttpMethod.POST.matches(request.getMethod())
                || !RUTAS_LIMITADAS.contains(request.getRequestURI());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain chain) throws ServletException, IOException {
        long ahora = System.currentTimeMillis();
        limpiarSiToca(ahora);

        String clave = ipCliente(request) + "|" + request.getRequestURI();
        Ventana v = ventanas.compute(clave, (k, actual) ->
                (actual == null || ahora - actual.inicio >= ventanaMs)
                        ? new Ventana(ahora, 1)
                        : new Ventana(actual.inicio, actual.cuenta + 1));

        if (v.cuenta > maximo) {
            long segundos = Math.max(1, (v.inicio + ventanaMs - ahora + 999) / 1000);
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setHeader("Retry-After", String.valueOf(segundos));
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding("UTF-8");
            response.getWriter().write("{\"timestamp\":\"" + LocalDateTime.now()
                    + "\",\"status\":429,\"error\":\"Too Many Requests\","
                    + "\"message\":\"Demasiados intentos. Espera " + segundos
                    + " segundos e inténtalo de nuevo.\",\"path\":\"" + request.getRequestURI() + "\"}");
            return;
        }
        chain.doFilter(request, response);
    }

    /** IP real del cliente (ver la nota de la clase sobre X-Forwarded-For). */
    static String ipCliente(HttpServletRequest request) {
        String remota = request.getRemoteAddr();
        String reenviada = request.getHeader("X-Forwarded-For");
        if (reenviada != null && !reenviada.isBlank() && esDireccionInterna(remota)) {
            // nginx añade la IP que ve al final de la lista: es la única confiable.
            String[] partes = reenviada.split(",");
            return partes[partes.length - 1].trim();
        }
        return remota;
    }

    private static boolean esDireccionInterna(String ip) {
        try {
            InetAddress dir = InetAddress.getByName(ip);
            return dir.isLoopbackAddress() || dir.isSiteLocalAddress() || dir.isLinkLocalAddress();
        } catch (Exception e) {
            return false;
        }
    }

    /** Descarta ventanas vencidas para que el mapa no crezca sin límite. */
    private void limpiarSiToca(long ahora) {
        if (ahora - ultimaLimpieza < ventanaMs) {
            return;
        }
        ultimaLimpieza = ahora;
        ventanas.entrySet().removeIf(e -> ahora - e.getValue().inicio >= ventanaMs);
    }

    private record Ventana(long inicio, int cuenta) {
    }
}
