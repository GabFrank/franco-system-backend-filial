package com.franco.dev.service.productos;

import com.franco.dev.domain.productos.PrecioPorSucursal;
import com.franco.dev.graphql.productos.resolver.PrecioPorSucursalResolver;
import com.franco.dev.service.productos.PrecioClienteFuente.Reserva;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Snapshot de reservas para que el POS sepa que precio es reservado, sin una consulta por precio. */
public class PrecioReservadoCacheTest {

    /** Reloj que se puede adelantar. */
    private static final class RelojMovil extends Clock {
        Instant ahora = Instant.parse("2026-12-02T12:00:00Z");
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return ahora; }
        void adelantar(long segundos) { ahora = ahora.plusSeconds(segundos); }
    }

    private PrecioClienteFuente fuente;
    private RelojMovil reloj;
    private PrecioReservadoCache cache;

    @BeforeEach
    public void setUp() {
        fuente = mock(PrecioClienteFuente.class);
        reloj = new RelojMovil();
        cache = new PrecioReservadoCache(fuente, reloj);
        when(fuente.todasActivas()).thenReturn(Arrays.asList(
                new Reserva(10L, 55L, "PAN - UNIDAD"), new Reserva(10L, 60L, "PAN - UNIDAD")));
    }

    @Test
    public void agrupaClientesPorPrecio() {
        Map<Long, Set<Long>> snapshot = cache.snapshot();
        assertEquals(1, snapshot.size());
        assertEquals(new java.util.HashSet<>(Arrays.asList(55L, 60L)), snapshot.get(10L));
    }

    @Test
    public void cacheaSesentaSegundos() {
        cache.snapshot();
        reloj.adelantar(59);
        cache.snapshot();
        verify(fuente, times(1)).todasActivas();
        reloj.adelantar(2);
        cache.snapshot();
        verify(fuente, times(2)).todasActivas();
    }

    @Test
    public void fallaDeRecargaConservaElAnterior() {
        cache.snapshot();
        when(fuente.todasActivas()).thenThrow(new RuntimeException("conexion caida"));
        reloj.adelantar(61);
        assertTrue(cache.snapshot().containsKey(10L));
    }

    @Test
    public void fallaSinAnteriorDevuelveVacio() {
        when(fuente.todasActivas()).thenThrow(new RuntimeException("conexion caida"));
        assertTrue(cache.snapshot().isEmpty());
    }

    @Test
    public void copiaDePrecioEspecialSigueReservada() {
        // PrecioEspecialLector devuelve una copia nueva con el mismo id: la reserva va por id.
        PrecioPorSucursalResolver resolver = new PrecioPorSucursalResolver();
        ReflectionTestUtils.setField(resolver, "precioReservadoCache", cache);
        PrecioPorSucursal copia = new PrecioPorSucursal();
        copia.setId(10L);
        copia.setPrecio(9000d);
        assertTrue(resolver.reservado(copia));
        assertEquals(Arrays.asList(55L, 60L), resolver.clientesReservadosIds(copia));
    }

    @Test
    public void precioSinReservaNoEsReservado() {
        PrecioPorSucursalResolver resolver = new PrecioPorSucursalResolver();
        ReflectionTestUtils.setField(resolver, "precioReservadoCache", cache);
        PrecioPorSucursal p = new PrecioPorSucursal();
        p.setId(20L);
        assertFalse(resolver.reservado(p));
        assertEquals(Collections.emptyList(), resolver.clientesReservadosIds(p));
    }
}
