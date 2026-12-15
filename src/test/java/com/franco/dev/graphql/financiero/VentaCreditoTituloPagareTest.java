package com.franco.dev.graphql.financiero;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Los pagarés del ticket de la venta a crédito se numeran 1/N..N/N, no "01/2", "11/2" (#774 del central). */
class VentaCreditoTituloPagareTest {

    @Test
    void numeraLosPagaresDesdeUno() {
        assertEquals("PAGARE A LA ORDEN 1/2", VentaCreditoGraphQL.tituloPagare(0, 2));
        assertEquals("PAGARE A LA ORDEN 2/2", VentaCreditoGraphQL.tituloPagare(1, 2));
    }
}
