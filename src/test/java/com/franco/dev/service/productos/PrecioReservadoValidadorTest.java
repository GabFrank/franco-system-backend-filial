package com.franco.dev.service.productos;

import com.franco.dev.service.productos.PrecioClienteFuente.Reserva;
import graphql.GraphQLException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.Environment;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.*;

/** Un precio reservado solo se vende al cliente habilitado; los demas precios no cambian. */
public class PrecioReservadoValidadorTest {

    private static final String SUFIJO = ": precio reservado para ciertos clientes. Cobrá por convenio o con "
            + "factura a un cliente habilitado, o cambiá el precio.";

    private PrecioClienteFuente fuente;
    private Environment env;
    private PrecioReservadoValidador validador;

    @BeforeEach
    public void setUp() {
        fuente = mock(PrecioClienteFuente.class);
        env = mock(Environment.class);
        when(env.getProperty("precio.reservado.habilitado", "true")).thenReturn("true");
        validador = new PrecioReservadoValidador(fuente, env);
    }

    private void reservas(Reserva... reservas) {
        when(fuente.porPrecios(anyCollection())).thenReturn(Arrays.asList(reservas));
    }

    private static Reserva reserva(long precioId, long clienteId, String descripcion) {
        return new Reserva(precioId, clienteId, descripcion);
    }

    @Test
    public void sinReservasPasa() {
        reservas();
        assertDoesNotThrow(() -> validador.exigir(null, Collections.singletonList(10L)));
    }

    @Test
    public void reservadoSinClienteRechaza() {
        reservas(reserva(10, 55, "PAN - UNIDAD"));
        GraphQLException e = assertThrows(GraphQLException.class,
                () -> validador.exigir(null, Collections.singletonList(10L)));
        assertEquals("«PAN - UNIDAD»" + SUFIJO, e.getMessage());
    }

    @Test
    public void reservadoConClienteCeroRechaza() {
        reservas(reserva(10, 55, "PAN - UNIDAD"));
        assertThrows(GraphQLException.class, () -> validador.exigir(0L, Collections.singletonList(10L)));
    }

    @Test
    public void reservadoConClienteHabilitadoPasa() {
        reservas(reserva(10, 55, "PAN - UNIDAD"), reserva(10, 60, "PAN - UNIDAD"));
        assertDoesNotThrow(() -> validador.exigir(55L, Collections.singletonList(10L)));
    }

    @Test
    public void reservadoConOtroClienteRechaza() {
        reservas(reserva(10, 55, "PAN - UNIDAD"));
        assertThrows(GraphQLException.class, () -> validador.exigir(56L, Collections.singletonList(10L)));
    }

    @Test
    public void variosItemsListaDescripcionesSinRepetir() {
        reservas(reserva(10, 55, "PAN - UNIDAD"), reserva(11, 55, "LECHE - CAJA"));
        GraphQLException e = assertThrows(GraphQLException.class,
                () -> validador.exigir(null, Arrays.asList(10L, 10L, 11L, 12L)));
        assertEquals("«PAN - UNIDAD, LECHE - CAJA»" + SUFIJO, e.getMessage());
    }

    @Test
    public void soloSeRechazanLosPreciosDelClienteNoHabilitado() {
        // El cliente 55 tiene el 10 pero no el 11: el mensaje nombra solo el 11.
        reservas(reserva(10, 55, "PAN - UNIDAD"), reserva(11, 60, "LECHE - CAJA"));
        GraphQLException e = assertThrows(GraphQLException.class,
                () -> validador.exigir(55L, Arrays.asList(10L, 11L)));
        assertEquals("«LECHE - CAJA»" + SUFIJO, e.getMessage());
    }

    @Test
    public void sinDescripcionNombraElPrecio() {
        // Precio huerfano (sin presentacion): concat_ws devuelve "" y el mensaje quedaria «».
        reservas(reserva(10, 55, ""), reserva(11, 55, null));
        GraphQLException e = assertThrows(GraphQLException.class,
                () -> validador.exigir(null, Arrays.asList(10L, 11L)));
        assertEquals("«precio 10, precio 11»" + SUFIJO, e.getMessage());
    }

    @Test
    public void idsNulosSeIgnoran() {
        assertDoesNotThrow(() -> validador.exigir(null, Arrays.asList(null, null)));
        assertDoesNotThrow(() -> validador.exigir(null, null));
        verify(fuente, never()).porPrecios(anyCollection());
    }

    @Test
    public void fallaDeLecturaRechaza() {
        when(fuente.porPrecios(anyCollection())).thenThrow(new RuntimeException("conexion caida"));
        GraphQLException e = assertThrows(GraphQLException.class,
                () -> validador.exigir(55L, Collections.singletonList(10L)));
        assertEquals("No se pudo verificar si hay precios reservados para clientes. Intentá de nuevo.", e.getMessage());
    }

    @Test
    public void interruptorApagadoPasa() {
        when(env.getProperty("precio.reservado.habilitado", "true")).thenReturn("false");
        reservas(reserva(10, 55, "PAN - UNIDAD"));
        assertDoesNotThrow(() -> validador.exigir(null, Collections.singletonList(10L)));
        verify(fuente, never()).porPrecios(anyCollection());
    }
}
