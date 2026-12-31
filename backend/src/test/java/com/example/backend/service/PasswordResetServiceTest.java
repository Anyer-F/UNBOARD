package com.example.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.example.backend.entity.CodigoRecuperacion;
import com.example.backend.repository.CodigoRecuperacionRepository;

@ExtendWith(MockitoExtension.class)
class PasswordResetServiceTest {

    @Mock
    private CodigoRecuperacionRepository repo;

    @Mock
    private CorreoService correoService;

    @InjectMocks
    private PasswordResetService service;

    private CodigoRecuperacion registro(String codigo, LocalDateTime creado, int intentos) {
        return CodigoRecuperacion.builder()
                .correo("ana@unbound.org")
                .codigoHash(PasswordResetService.hash(codigo))
                .fechaCreacion(creado)
                .expiracion(creado.plusMinutes(PasswordResetService.EXPIRACION_MINUTOS))
                .intentos(intentos)
                .build();
    }

    @Test
    void generaGuardaSoloHashYEnviaPorCorreo() {
        when(repo.findFirstByCorreoOrderByFechaCreacionDesc("ana@unbound.org")).thenReturn(Optional.empty());

        service.generarYEnviarCodigo("  Ana@UNBOUND.org ");

        ArgumentCaptor<CodigoRecuperacion> guardado = ArgumentCaptor.forClass(CodigoRecuperacion.class);
        verify(repo).save(guardado.capture());
        ArgumentCaptor<String> codigo = ArgumentCaptor.forClass(String.class);
        verify(correoService).enviarCodigoRecuperacion(eq("ana@unbound.org"), codigo.capture(), anyInt());

        assertTrue(codigo.getValue().matches("[0-9]{6}"));
        assertNotEquals(codigo.getValue(), guardado.getValue().getCodigoHash());
        assertEquals(PasswordResetService.hash(codigo.getValue()), guardado.getValue().getCodigoHash());
        verify(repo).eliminarPorCorreo("ana@unbound.org");
    }

    @Test
    void noGeneraOtroCodigoAntesDeLaEspera() {
        when(repo.findFirstByCorreoOrderByFechaCreacionDesc("ana@unbound.org"))
                .thenReturn(Optional.of(registro("123456", LocalDateTime.now().minusSeconds(10), 0)));

        service.generarYEnviarCodigo("ana@unbound.org");

        verify(repo, never()).save(any());
        verify(correoService, never()).enviarCodigoRecuperacion(anyString(), anyString(), anyInt());
    }

    @Test
    void validaCodigoCorrecto() {
        when(repo.findFirstByCorreoOrderByFechaCreacionDesc("ana@unbound.org"))
                .thenReturn(Optional.of(registro("123456", LocalDateTime.now(), 0)));

        assertTrue(service.validarCodigo("ana@unbound.org", " 123456 "));
        verify(repo, never()).save(any());
    }

    @Test
    void codigoIncorrectoSumaIntento() {
        CodigoRecuperacion r = registro("123456", LocalDateTime.now(), 0);
        when(repo.findFirstByCorreoOrderByFechaCreacionDesc("ana@unbound.org")).thenReturn(Optional.of(r));

        assertFalse(service.validarCodigo("ana@unbound.org", "000000"));
        assertEquals(1, r.getIntentos());
        verify(repo).save(r);
    }

    @Test
    void codigoBloqueadoTrasMaximoDeIntentos() {
        when(repo.findFirstByCorreoOrderByFechaCreacionDesc("ana@unbound.org"))
                .thenReturn(Optional.of(registro("123456", LocalDateTime.now(), PasswordResetService.MAX_INTENTOS)));

        assertFalse(service.validarCodigo("ana@unbound.org", "123456"));
    }

    @Test
    void codigoExpiradoNoEsValido() {
        when(repo.findFirstByCorreoOrderByFechaCreacionDesc("ana@unbound.org"))
                .thenReturn(Optional.of(registro("123456", LocalDateTime.now().minusMinutes(30), 0)));

        assertFalse(service.validarCodigo("ana@unbound.org", "123456"));
    }
}
