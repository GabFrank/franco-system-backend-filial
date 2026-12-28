package com.franco.dev.config;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;
import org.springframework.retry.annotation.Retryable;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** Issue #323: con el pool agotado un pedido tiene que fallar en segundos; antes tardaba 332 s. */
public class EsperaDeConexionTest {

    @Test
    public void sinConexionesElPedidoFallaEnSegundos() throws Exception {
        long espera = Long.parseLong(PropertiesLoaderUtils.loadProperties(new ClassPathResource("application.properties"))
                .getProperty("spring.datasource.hikari.connection-timeout", "30000").trim());
        Retryable reintento = RetryableDataSource.class.getMethod("getConnection").getAnnotation(Retryable.class);
        double total = espera;
        double pausa = reintento.backoff().value();
        for (int i = 1; i < reintento.maxAttempts(); i++) {
            total += Math.min(pausa, reintento.backoff().maxDelay()) + espera;
            pausa *= reintento.backoff().multiplier();
        }
        assertTrue(total <= 15_000, "un pedido sin conexion esperaria " + (long) total + " ms");
    }
}
