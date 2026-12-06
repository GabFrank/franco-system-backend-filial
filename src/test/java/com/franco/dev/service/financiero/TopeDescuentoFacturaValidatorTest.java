package com.franco.dev.service.financiero;

import com.franco.dev.domain.financiero.ConfiguracionCobro;
import com.franco.dev.domain.personas.Cliente;
import com.franco.dev.domain.personas.GrupoConvenio;
import com.franco.dev.service.personas.GrupoConvenioFuente;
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
    @Mock private GrupoConvenioFuente grupoFuente;

    private TopeDescuentoFacturaValidator validator;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.initMocks(this);
        validator = new TopeDescuentoFacturaValidator(clienteService, configuracionCobroService, grupoFuente);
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

    private void grupo(String nombre, String tope) {
        GrupoConvenio g = new GrupoConvenio(3L, nombre, tope == null ? null : new BigDecimal(tope), null, true);
        when(grupoFuente.principalActivo(5L)).thenReturn(Optional.of(g));
    }

    @Test
    void clienteSinTopeConGrupoUsaElDelGrupo() {
        cliente(null);
        grupo("Bodega", "30");
        global(true, "10");
        assertEquals(0, new BigDecimal("30").compareTo(validator.topePropio(5L)));
        assertDoesNotThrow(() -> validator.validar(5L, 25000d, 75000d, 25000d));
    }

    @Test
    void topeDelGrupoGanaAlDelCliente() {
        cliente("10");
        grupo("Bodega", "30");
        assertEquals(0, new BigDecimal("30").compareTo(validator.topePropio(5L)));
    }

    @Test
    void conGrupoConTopeElMensajeNombraAlGrupoAunqueElClienteTengaTope() {
        cliente("50");
        grupo("Bodega", "20");
        global(true, "10");
        GraphQLException e = assertThrows(GraphQLException.class,
                () -> validator.validar(5L, 25000d, 75000d, 25000d));
        assertTrue(e.getMessage().contains("del grupo Bodega (20%)"), e.getMessage());
    }

    @Test
    void grupoSinTopeDejaElTopeDelCliente() {
        cliente("10");
        grupo("Bodega", null);
        assertEquals(0, new BigDecimal("10").compareTo(validator.topePropio(5L)));
    }

    @Test
    void grupoSinTopeCaeAlGlobal() {
        cliente(null);
        grupo("Bodega", null);
        global(true, "10");
        assertNull(validator.topePropio(5L));
        assertThrows(GraphQLException.class, () -> validator.validar(5L, 11000d, 89000d, 11000d));
    }

    @Test
    void sinGrupoActivoNoHayTopePropio() {
        cliente(null);
        when(grupoFuente.principalActivo(5L)).thenReturn(Optional.empty());
        assertNull(validator.topePropio(5L));
    }

    @Test
    void mensajeNombraAlGrupo() {
        cliente(null);
        grupo("Bodega", "20");
        global(true, "10");
        GraphQLException e = assertThrows(GraphQLException.class,
                () -> validator.validar(5L, 25000d, 75000d, 25000d));
        assertTrue(e.getMessage().contains("del grupo Bodega (20%)"), e.getMessage());
    }

    @Test
    void sinDescuentoCobroNoValida() {
        assertDoesNotThrow(() -> validator.validar(5L, null, 80000d, 20000d));
        verifyNoInteractions(clienteService, configuracionCobroService, grupoFuente);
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
        verifyNoInteractions(clienteService, configuracionCobroService, grupoFuente);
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
