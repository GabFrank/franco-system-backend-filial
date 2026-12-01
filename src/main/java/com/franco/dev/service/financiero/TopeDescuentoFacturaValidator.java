package com.franco.dev.service.financiero;

import com.franco.dev.domain.financiero.ConfiguracionCobro;
import com.franco.dev.domain.personas.Cliente;
import com.franco.dev.service.personas.ClienteService;
import graphql.GraphQLException;
import lombok.AllArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

/**
 * Valida que el descuento de cobro de una factura no pase el tope: el del cliente si lo tiene, o el global
 * de la configuracion de cobro si esta habilitado. Misma cuenta que {@code topeDescuento} del desktop.
 */
@Service
@AllArgsConstructor
public class TopeDescuentoFacturaValidator {

    /** Tolerancia por redondeo: 1 unidad de la moneda de la empresa (100 centesimos). */
    private static final long TOLERANCIA_CENTESIMOS = 100L;

    private final ClienteService clienteService;
    private final ConfiguracionCobroService configuracionCobroService;

    public void validar(Long clienteId, Double descuentoCobro, Double totalFinal, Double descuento) {
        if (descuentoCobro == null || descuentoCobro <= 0) {
            return;
        }
        // Sin total no hay base para el tope: con base 0 se rechazaria cualquier descuento. Se deja pasar.
        if (totalFinal == null) {
            return;
        }
        BigDecimal pct = null;
        boolean delCliente = false;
        if (clienteId != null) {
            Cliente cliente = clienteService.findById(clienteId).orElse(null);
            if (cliente != null && cliente.getDescuentoTopePorcentaje() != null) {
                pct = cliente.getDescuentoTopePorcentaje();
                delCliente = true;
            }
        }
        if (pct == null) {
            ConfiguracionCobro config = configuracionCobroService.findOrDefault();
            if (config != null && Boolean.TRUE.equals(config.getDescuentoConTope())) {
                pct = config.getDescuentoTopePorcentaje();
            }
        }
        if (pct == null) {
            return;
        }
        double base = totalFinal + (descuento == null ? 0d : descuento);
        long topeCentesimos = (long) Math.floor(base * pct.doubleValue());
        long pedidoCentesimos = Math.round(descuentoCobro * 100);
        if (pedidoCentesimos > topeCentesimos + TOLERANCIA_CENTESIMOS) {
            String p = pct.stripTrailingZeros().toPlainString();
            throw new GraphQLException(delCliente
                    ? "El descuento supera el tope del cliente (" + p + "%)."
                    : "El descuento supera el tope del " + p + "% del total.");
        }
    }
}
