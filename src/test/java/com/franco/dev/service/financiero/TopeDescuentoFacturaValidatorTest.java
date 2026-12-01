package com.franco.dev.service.financiero;

import com.franco.dev.domain.financiero.ConfiguracionCobro;
import com.franco.dev.domain.personas.Cliente;
import com.franco.dev.service.personas.ClienteService;
import graphql.GraphQLException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TopeDescuentoFacturaValidatorTest {

    @Mock private ClienteService clienteService;
    @Mock private ConfiguracionCobroService configuracionCobroService;

    private TopeDescuentoFacturaValidator validator;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.initMocks(this);
        validator = new TopeDescuentoFacturaValidator(clienteService, configuracionCobroService);
    }

    private void cliente(String tope) {
        Cliente c = new Cliente();
        c.setId(5L);
        c.setDescuentoTopePorcentaje(tope == null ? null : new BigDecimal(tope));
        when(clienteService.findById(5L)).thenReturn(Optional.of(c));
    }

    private void global(boolean conTope, String pct) {
        ConfiguracionCobro cfg = new ConfiguracionCobro();
        cfg.setDescuentoConTope(conTope);
        cfg.setDescuentoTopePorcentaje(new BigDecimal(pct));
        when(configuracionCobroService.findOrDefault()).thenReturn(cfg);
    }

    @Test
    void sinDescuentoCobroNoValida() {
        assertDoesNotThrow(() -> validator.validar(5L, null, 80000d, 20000d));
        verifyNoInteractions(clienteService, configuracionCobroService);
    }

    @Test
    void clienteConTopePropioPermiteMasQueElGlobal() {
        cliente("25");
        global(true, "10");
        assertDoesNotThrow(() -> validator.validar(5L, 25000d, 75000d, 25000d));
    }

    @Test
    void clienteConTopePropioRechazaSiPasa() {
        cliente("25");
        global(true, "10");
        GraphQLException e = assertThrows(GraphQLException.class,
                () -> validator.validar(5L, 30000d, 70000d, 30000d));
        assertTrue(e.getMessage().contains("25"));
        assertTrue(e.getMessage().contains("cliente"));
    }

    @Test
    void clienteConTopeMenorQueElGlobalManda() {
        cliente("5");
        global(true, "15");
        assertThrows(GraphQLException.class, () -> validator.validar(5L, 10000d, 90000d, 10000d));
    }

    @Test
    void sinTopeDelClienteUsaElGlobal() {
        cliente(null);
        global(true, "10");
        assertThrows(GraphQLException.class, () -> validator.validar(5L, 15000d, 85000d, 15000d));
        assertDoesNotThrow(() -> validator.validar(5L, 10000d, 90000d, 10000d));
    }

    @Test
    void sinClienteYGlobalSinTopeNoValida() {
        global(false, "10");
        assertDoesNotThrow(() -> validator.validar(null, 50000d, 50000d, 50000d));
    }

    @Test
    void sinTotalFinalNoValida() {
        cliente("5");
        global(true, "5");
        assertDoesNotThrow(() -> validator.validar(5L, 50000d, null, 50000d));
        verifyNoInteractions(clienteService, configuracionCobroService);
    }

    @Test
    void toleraHastaUnaUnidadSobreElTope() {
        cliente("25");
        // Base 100.000, tope 25.000: 25.001 entra por la tolerancia de 1 unidad.
        assertDoesNotThrow(() -> validator.validar(5L, 25001d, 74999d, 25001d));
    }

    @Test
    void rechazaPasadaLaTolerancia() {
        cliente("25");
        // Base 100.000, tope 25.000: 25.001,01 ya pasa la tolerancia.
        assertThrows(GraphQLException.class, () -> validator.validar(5L, 25001.01d, 74998.99d, 25001.01d));
    }
}
