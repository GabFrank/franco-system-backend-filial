package com.franco.dev.service.financiero;

import com.franco.dev.domain.financiero.ConfiguracionCobro;
import com.franco.dev.domain.personas.Cliente;
import com.franco.dev.domain.personas.GrupoConvenio;
import com.franco.dev.service.personas.GrupoConvenioFuente;
import com.franco.dev.service.personas.ClienteService;
import graphql.GraphQLException;
import lombok.AllArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * Valida que el descuento de cobro de una factura no pase el tope: el del cliente si lo tiene, si no el de
 * su grupo de convenio principal activo (#735), o el global de la configuracion de cobro si esta habilitado. Misma cuenta que {@code topeDescuento} del desktop.
 */
@Service
@AllArgsConstructor
public class TopeDescuentoFacturaValidator {

    /** Tolerancia por redondeo: 1 unidad de la moneda de la empresa (100 centesimos). */
    private static final long TOLERANCIA_CENTESIMOS = 100L;

    private final ClienteService clienteService;
    private final ConfiguracionCobroService configuracionCobroService;
    private final GrupoConvenioFuente grupoConvenioFuente;

    public void validar(Long clienteId, Double descuentoCobro, Double totalFinal, Double descuento) {
        if (descuentoCobro == null || descuentoCobro <= 0) {
            return;
        }
        // Sin total no hay base para el tope: con base 0 se rechazaria cualquier descuento. Se deja pasar.
        if (totalFinal == null) {
            return;
        }
        // El grupo principal con tope manda sobre el del cliente (#735): el cliente no puede tener uno propio ahi.
        BigDecimal pct = null;
        String origen = null;
        Optional<GrupoConvenio> grupo = grupoConTope(clienteId);
        if (grupo.isPresent()) {
            pct = grupo.get().getDescuentoTopePorcentaje();
            origen = "del grupo " + grupo.get().getNombre();
        } else {
            pct = topeDelCliente(clienteId);
            if (pct != null) origen = "del cliente";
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
        if (superaTope(descuentoCobro, base, pct)) {
            String p = pct.stripTrailingZeros().toPlainString();
            throw new GraphQLException(origen != null
                    ? "El descuento supera el tope " + origen + " (" + p + "%)."
                    : "El descuento supera el tope del " + p + "% del total.");
        }
    }

    /**
     * El tope que no es el global: el del grupo de convenio principal activo (> 0) o, si el grupo no tiene, el propio
     * del cliente (> 0). {@code null} = rige el global. Lo usan la factura y la venta por convenio, donde habilita el
     * descuento (#291, #735). El grupo manda: con grupo con tope, el del cliente no rige.
     */
    public BigDecimal topePropio(Long clienteId) {
        Optional<BigDecimal> delGrupo = grupoConTope(clienteId).map(GrupoConvenio::getDescuentoTopePorcentaje);
        return delGrupo.isPresent() ? delGrupo.get() : topeDelCliente(clienteId);
    }

    private BigDecimal topeDelCliente(Long clienteId) {
        if (clienteId == null) {
            return null;
        }
        Cliente cliente = clienteService.findById(clienteId).orElse(null);
        BigDecimal pct = cliente != null ? cliente.getDescuentoTopePorcentaje() : null;
        return pct != null && pct.signum() > 0 ? pct : null;
    }

    /** El grupo principal activo del cliente, solo si tiene un tope (> 0). */
    private Optional<GrupoConvenio> grupoConTope(Long clienteId) {
        if (clienteId == null) return Optional.empty();
        return grupoConvenioFuente.principalActivo(clienteId)
                .filter(g -> g.getDescuentoTopePorcentaje() != null && g.getDescuentoTopePorcentaje().signum() > 0);
    }

    /**
     * Si {@code descuento} pasa el {@code pct}% de {@code base} (las dos en la moneda de la empresa), con la
     * tolerancia de redondeo. En centesimos, como el desktop.
     */
    public static boolean superaTope(double descuento, double base, BigDecimal pct) {
        long topeCentesimos = (long) Math.floor(base * pct.doubleValue());
        long pedidoCentesimos = Math.round(descuento * 100);
        return pedidoCentesimos > topeCentesimos + TOLERANCIA_CENTESIMOS;
    }

    /** El aviso del tope: solo el porcentaje, sin nombrar pantallas. */
    public static String mensajeTope(BigDecimal pct) {
        return "El descuento supera el tope de " + pct.stripTrailingZeros().toPlainString() + "%.";
    }
}
