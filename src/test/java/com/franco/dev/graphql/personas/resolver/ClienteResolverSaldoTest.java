package com.franco.dev.graphql.personas.resolver;

import com.franco.dev.domain.personas.Cliente;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Red de convenios (#746, condición de encendido): la filial no conoce el crédito disponible, que solo calcula el
 * central. Si el desktop cae a la filial porque no hay conexión con el central, el saldo tiene que ser 0 para que el
 * diálogo de venta a crédito la bloquee («No posee saldo suficiente») y ninguna venta a convenio pase el límite.
 */
class ClienteResolverSaldoTest {

    @Test
    void sinCentralElSaldoEsCeroAunqueElClienteTengaCredito() {
        Cliente c = new Cliente();
        c.setCredito(300000f);
        assertEquals(0.0, new ClienteResolver().saldo(c));
    }
}
