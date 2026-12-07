package com.franco.dev.service.productos;

import com.franco.dev.domain.productos.Combo;
import com.franco.dev.repository.productos.ComboRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.Environment;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ComboServiceTest {

    private ComboRepository repository;
    private Environment env;
    private ComboService service;

    @BeforeEach
    void setUp() {
        repository = mock(ComboRepository.class);
        env = mock(Environment.class);
        service = new ComboService(repository, env);
    }

    @Test
    void codigoVacioNoConsulta() {
        assertNull(service.porCodigo(null));
        assertNull(service.porCodigo("   "));
        verifyNoInteractions(repository);
    }

    @Test
    void normalizaElCodigoYUsaLaSucursalPropia() {
        when(env.getProperty("sucursalId")).thenReturn(" 24 ");
        Combo combo = new Combo();
        when(repository.findDisponible("CANASTA-1", 24L)).thenReturn(combo);

        assertSame(combo, service.porCodigo("  canasta-1 "));
    }

    @Test
    void sinSucursalConfiguradaSoloValenLosDeTodas() {
        when(env.getProperty("sucursalId")).thenReturn(null);
        service.porCodigo("00001");
        when(env.getProperty("sucursalId")).thenReturn("x");
        service.porCodigo("00001");
        verify(repository, times(2)).findDisponible(eq("00001"), eq(-1L));
    }
}
