package com.franco.dev.service.productos;

import com.franco.dev.service.productos.PrecioClienteFuente.Reserva;
import graphql.GraphQLException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Un precio reservado para clientes (productos.precio_cliente) solo se vende al cliente habilitado:
 * por convenio o con factura a ese cliente. Se llama al guardar la venta, antes de escribir nada
 * (SPEC-PRECIO-RESERVADO-CLIENTE.md en el central).
 * <p>
 * Al reves que {@link PrecioEspecialLector}, una falla de lectura RECHAZA: dejar pasar abriria el
 * precio barato a cualquiera. {@code precio.reservado.habilitado=false} apaga el control sin deploy.
 */
@Service
public class PrecioReservadoValidador {

    private static final Logger log = LoggerFactory.getLogger(PrecioReservadoValidador.class);
    static final String SIN_VERIFICAR = "No se pudo verificar si hay precios reservados para clientes. Intentá de nuevo.";
    static final String SUFIJO = ": precio reservado para ciertos clientes. Cobrá por convenio o con factura a "
            + "un cliente habilitado, o cambiá el precio.";

    private final PrecioClienteFuente fuente;
    private final Environment env;

    public PrecioReservadoValidador(PrecioClienteFuente fuente, Environment env) {
        this.fuente = fuente;
        this.env = env;
    }

    /**
     * @param clienteEfectivoId el cliente del convenio o de la factura; null (o 0, consumidor final) si no hay
     * @param precioIds         los precio_por_sucursal de los items de la venta (se ignoran los null)
     */
    public void exigir(Long clienteEfectivoId, Collection<Long> precioIds) {
        if (precioIds == null || !habilitado()) return;
        Set<Long> ids = precioIds.stream().filter(Objects::nonNull).collect(Collectors.toCollection(LinkedHashSet::new));
        if (ids.isEmpty()) return;
        List<Reserva> reservas;
        try {
            reservas = fuente.porPrecios(ids);
        } catch (Exception ex) {
            log.error("No se pudieron leer los precios reservados; se rechaza la venta: {}", ex.getMessage(), ex);
            throw new GraphQLException(SIN_VERIFICAR);
        }
        Map<Long, Set<Long>> clientesPorPrecio = new HashMap<>();
        Map<Long, String> descripcionPorPrecio = new HashMap<>();
        for (Reserva r : reservas) {
            clientesPorPrecio.computeIfAbsent(r.getPrecioId(), k -> new HashSet<>()).add(r.getClienteId());
            descripcionPorPrecio.putIfAbsent(r.getPrecioId(), r.getDescripcion());
        }
        Set<String> rechazados = new LinkedHashSet<>();
        for (Long id : ids) {
            Set<Long> habilitados = clientesPorPrecio.get(id);
            if (habilitados != null && (clienteEfectivoId == null || !habilitados.contains(clienteEfectivoId))) {
                String descripcion = descripcionPorPrecio.get(id);
                rechazados.add(descripcion == null || descripcion.trim().isEmpty() ? "precio " + id : descripcion.trim());
            }
        }
        if (!rechazados.isEmpty()) {
            throw new GraphQLException("«" + String.join(", ", rechazados) + "»" + SUFIJO);
        }
    }

    private boolean habilitado() {
        return !"false".equalsIgnoreCase(String.valueOf(env.getProperty("precio.reservado.habilitado", "true")).trim());
    }
}
