package com.franco.dev.service.productos;

import com.franco.dev.service.productos.PrecioClienteFuente.Reserva;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Foto de las reservas activas (precio -> clientes habilitados) para los campos
 * {@code PrecioPorSucursal.reservado} y {@code clientesReservadosIds}, que el POS usa para avisar
 * antes de cobrar. Se relee cada 60 s: una consulta por precio seria una por cada fila del POS.
 * <p>
 * Es solo para mostrar. El control que vale es {@link PrecioReservadoValidador}, que lee fresco al
 * guardar la venta. Si la relectura falla se sigue con la foto anterior.
 */
@Service
public class PrecioReservadoCache {

    private static final Logger log = LoggerFactory.getLogger(PrecioReservadoCache.class);
    static final Duration VIGENCIA = Duration.ofSeconds(60);

    private final PrecioClienteFuente fuente;
    private final Clock clock;
    private volatile Map<Long, Set<Long>> foto = Collections.emptyMap();
    private volatile Instant leidaEn;

    @Autowired
    public PrecioReservadoCache(PrecioClienteFuente fuente) {
        this(fuente, Clock.systemUTC());
    }

    PrecioReservadoCache(PrecioClienteFuente fuente, Clock clock) {
        this.fuente = fuente;
        this.clock = clock;
    }

    public Map<Long, Set<Long>> snapshot() {
        Instant ahora = clock.instant();
        if (leidaEn == null || Duration.between(leidaEn, ahora).compareTo(VIGENCIA) > 0) {
            synchronized (this) {
                if (leidaEn == null || Duration.between(leidaEn, ahora).compareTo(VIGENCIA) > 0) {
                    try {
                        Map<Long, Set<Long>> nueva = new HashMap<>();
                        for (Reserva r : fuente.todasActivas()) {
                            nueva.computeIfAbsent(r.getPrecioId(), k -> new TreeSet<>()).add(r.getClienteId());
                        }
                        foto = Collections.unmodifiableMap(nueva);
                    } catch (Exception ex) {
                        log.warn("No se pudieron releer los precios reservados; se sigue con la foto anterior: {}",
                                ex.getMessage());
                    }
                    leidaEn = ahora;
                }
            }
        }
        return foto;
    }
}
