package com.franco.dev.graphql.personas.resolver;

import com.franco.dev.domain.personas.Cliente;
import com.franco.dev.domain.personas.GrupoConvenio;
import com.franco.dev.service.financiero.TopeDescuentoFacturaValidator;
import com.franco.dev.service.personas.GrupoConvenioFuente;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** #735: el desktop pide a la filial el tope efectivo (cliente o grupo) y el grupo principal del cliente. */
class ClienteResolverGrupoConvenioTest {

    private ClienteResolver resolver;
    private TopeDescuentoFacturaValidator topes;
    private GrupoConvenioFuente grupos;
    private Cliente cliente;

    @BeforeEach
    void setUp() {
        resolver = new ClienteResolver();
        topes = mock(TopeDescuentoFacturaValidator.class);
        grupos = mock(GrupoConvenioFuente.class);
        ReflectionTestUtils.setField(resolver, "topeDescuentoValidator", topes);
        ReflectionTestUtils.setField(resolver, "grupoConvenioFuente", grupos);
        cliente = new Cliente();
        cliente.setId(5L);
    }

    @Test
    void descuentoTopeEfectivoEsElTopePropioDelValidador() {
        when(topes.topePropio(5L)).thenReturn(new BigDecimal("30"));
        assertEquals(30d, resolver.descuentoTopeEfectivo(cliente));
    }

    @Test
    void sinTopePropioNiDeGrupoEsNull() {
        when(topes.topePropio(5L)).thenReturn(null);
        assertNull(resolver.descuentoTopeEfectivo(cliente));
    }

    @Test
    void grupoPrincipalEsElActivo() {
        GrupoConvenio g = new GrupoConvenio(3L, "Bodega", null, null, true);
        when(grupos.principalActivo(5L)).thenReturn(Optional.of(g));
        assertSame(g, resolver.grupoPrincipal(cliente));
    }

    @Test
    void sinGrupoPrincipalEsNull() {
        when(grupos.principalActivo(5L)).thenReturn(Optional.empty());
        assertNull(resolver.grupoPrincipal(cliente));
    }
}
