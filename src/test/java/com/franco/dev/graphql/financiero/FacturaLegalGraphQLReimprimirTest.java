package com.franco.dev.graphql.financiero;

import com.franco.dev.domain.financiero.FacturaLegal;
import com.franco.dev.domain.financiero.PdvCaja;
import com.franco.dev.domain.operaciones.Venta;
import com.franco.dev.service.financiero.FacturaLegalItemService;
import com.franco.dev.service.financiero.FacturaLegalService;
import com.franco.dev.service.financiero.PdvCajaService;
import graphql.GraphQLException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** reimprimirFacturaLegal (expuesta en #301) exige el acceso a la caja de la factura, como ticketEscpos. */
class FacturaLegalGraphQLReimprimirTest {

    @Mock private FacturaLegalService service;
    @Mock private FacturaLegalItemService facturaLegalItemService;
    @Mock private PdvCajaService pdvCajaService;
    @InjectMocks private FacturaLegalGraphQL facturaLegalGraphQL;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.initMocks(this);
    }

    @Test
    void sinAccesoALaCajaRechazaSinImprimir() {
        PdvCaja caja = new PdvCaja();
        caja.setId(1185L);
        FacturaLegal factura = new FacturaLegal();
        factura.setId(9L);
        factura.setCaja(caja);
        when(service.findById(9L)).thenReturn(Optional.of(factura));
        doThrow(new GraphQLException("Sin acceso")).when(pdvCajaService).exigirAccesoARegistroDeCaja(caja);

        assertThrows(GraphQLException.class, () -> facturaLegalGraphQL.reimprimirFacturaLegal(9L, 24L, "ticket"));
        verifyNoInteractions(facturaLegalItemService);
    }

    @Test
    void facturaSinCajaControlaLaCajaDeSuVenta() {
        PdvCaja caja = new PdvCaja();
        caja.setId(1200L);
        Venta venta = new Venta();
        venta.setCaja(caja);
        FacturaLegal factura = new FacturaLegal();
        factura.setId(9L);
        factura.setVenta(venta);
        when(service.findById(9L)).thenReturn(Optional.of(factura));
        doThrow(new GraphQLException("Sin acceso")).when(pdvCajaService).exigirAccesoARegistroDeCaja(caja);

        assertThrows(GraphQLException.class, () -> facturaLegalGraphQL.reimprimirFacturaLegal(9L, 24L, "ticket"));
    }

    @Test
    void facturaInexistenteDevuelveFalse() {
        when(service.findById(9L)).thenReturn(Optional.empty());

        assertFalse(facturaLegalGraphQL.reimprimirFacturaLegal(9L, 24L, "ticket"));
        verifyNoInteractions(pdvCajaService);
    }
}
