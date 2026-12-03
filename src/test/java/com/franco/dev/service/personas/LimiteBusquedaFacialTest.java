package com.franco.dev.service.personas;

import graphql.GraphQLException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static com.franco.dev.service.personas.LimiteBusquedaFacial.MAX_BUSQUEDAS;
import static com.franco.dev.service.personas.LimiteBusquedaFacial.VENTANA_MS;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class LimiteBusquedaFacialTest {

    private final AtomicLong ahora = new AtomicLong(1_000_000L);
    private final LimiteBusquedaFacial limite = new LimiteBusquedaFacial();

    @BeforeEach
    void armar() {
        limite.setClock(new Clock() {
            public ZoneOffset getZone() { return ZoneOffset.UTC; }
            public Clock withZone(ZoneId z) { return this; }
            public Instant instant() { return Instant.ofEpochMilli(ahora.get()); }
        });
        sesion("CAJA1");
    }

    @AfterEach
    void limpiar() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void alTopeRechaza() {
        for (int i = 0; i < MAX_BUSQUEDAS; i++) limite.exigirDisponible();
        GraphQLException e = assertThrows(GraphQLException.class, limite::exigirDisponible);
        assertEquals(LimiteBusquedaFacial.MENSAJE, e.getMessage());
    }

    @Test
    void laVentanaVence() {
        for (int i = 0; i < MAX_BUSQUEDAS; i++) limite.exigirDisponible();
        ahora.addAndGet(VENTANA_MS - 1);
        assertThrows(GraphQLException.class, limite::exigirDisponible);
        ahora.addAndGet(1);
        assertDoesNotThrow(limite::exigirDisponible);
    }

    @Test
    void cadaSesionTieneSuCuenta() {
        for (int i = 0; i < MAX_BUSQUEDAS; i++) limite.exigirDisponible();
        sesion("caja2");
        assertDoesNotThrow(limite::exigirDisponible);
        sesion(" caja1 ");
        assertThrows(GraphQLException.class, limite::exigirDisponible);
    }

    @Test
    void rafagaEnParaleloNoPasaDelTope() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(16);
        AtomicInteger pasaron = new AtomicInteger();
        List<Future<?>> f = new ArrayList<>();
        for (int i = 0; i < MAX_BUSQUEDAS + 200; i++) {
            f.add(pool.submit(() -> {
                SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken("CAJA1", null));
                try { limite.exigirDisponible(); pasaron.incrementAndGet(); } catch (GraphQLException ignored) { }
            }));
        }
        for (Future<?> x : f) x.get();
        pool.shutdown();
        assertEquals(MAX_BUSQUEDAS, pasaron.get());
    }

    private static void sesion(String nick) {
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken(nick, null));
    }
}
