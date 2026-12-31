package com.example.backend.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class LimiteIntentosFilterTest {

    private static MockHttpServletRequest peticion(String ruta, String ip) {
        MockHttpServletRequest req = new MockHttpServletRequest("POST", ruta);
        req.setRemoteAddr(ip);
        return req;
    }

    private static int enviar(LimiteIntentosFilter filtro, MockHttpServletRequest req) throws Exception {
        MockHttpServletResponse res = new MockHttpServletResponse();
        filtro.doFilter(req, res, new MockFilterChain());
        return res.getStatus();
    }

    @Test
    void bloqueaAlSuperarElMaximoYDevuelveRetryAfter() throws Exception {
        LimiteIntentosFilter filtro = new LimiteIntentosFilter(3, 60);
        for (int i = 0; i < 3; i++) {
            assertEquals(200, enviar(filtro, peticion("/api/auth/login", "203.0.113.5")));
        }
        MockHttpServletResponse res = new MockHttpServletResponse();
        filtro.doFilter(peticion("/api/auth/login", "203.0.113.5"), res, new MockFilterChain());
        assertEquals(429, res.getStatus());
        assertNotNull(res.getHeader("Retry-After"));
    }

    @Test
    void cuentaPorIpYPorEndpoint() throws Exception {
        LimiteIntentosFilter filtro = new LimiteIntentosFilter(1, 60);
        assertEquals(200, enviar(filtro, peticion("/api/auth/login", "203.0.113.5")));
        assertEquals(429, enviar(filtro, peticion("/api/auth/login", "203.0.113.5")));
        // Otra IP y otro endpoint tienen su propio contador
        assertEquals(200, enviar(filtro, peticion("/api/auth/login", "203.0.113.6")));
        assertEquals(200, enviar(filtro, peticion("/api/auth/recuperar-password", "203.0.113.5")));
    }

    @Test
    void noLimitaOtrasRutasNiOtrosMetodos() throws Exception {
        LimiteIntentosFilter filtro = new LimiteIntentosFilter(1, 60);
        for (int i = 0; i < 5; i++) {
            assertEquals(200, enviar(filtro, peticion("/api/actividades", "203.0.113.5")));
            MockHttpServletRequest get = peticion("/api/auth/login", "203.0.113.5");
            get.setMethod("GET");
            assertEquals(200, enviar(filtro, get));
        }
    }

    @Test
    void soloConfiaEnXForwardedForSiVieneDeUnaRedInterna() {
        // Desde nginx (red de Docker): se usa la IP que nginx agregó al final
        MockHttpServletRequest desdeNginx = peticion("/api/auth/login", "172.18.0.5");
        desdeNginx.addHeader("X-Forwarded-For", "1.2.3.4, 198.51.100.7");
        assertEquals("198.51.100.7", LimiteIntentosFilter.ipCliente(desdeNginx));

        // Directo desde Internet: la cabecera se ignora (podría ser falsa)
        MockHttpServletRequest directo = peticion("/api/auth/login", "203.0.113.5");
        directo.addHeader("X-Forwarded-For", "10.0.0.1");
        assertEquals("203.0.113.5", LimiteIntentosFilter.ipCliente(directo));
    }

    @Test
    void conMaximoCeroQuedaDesactivado() throws Exception {
        LimiteIntentosFilter filtro = new LimiteIntentosFilter(0, 60);
        for (int i = 0; i < 50; i++) {
            assertEquals(200, enviar(filtro, peticion("/api/auth/login", "203.0.113.5")));
        }
    }
}
