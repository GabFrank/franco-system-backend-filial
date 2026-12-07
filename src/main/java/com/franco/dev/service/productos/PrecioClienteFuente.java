package com.franco.dev.service.productos;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * Lee productos.precio_cliente (precios reservados para clientes) por JDBC, fuera de Hibernate,
 * por el mismo motivo que {@link PrecioEspecialFuente}: una consulta JPA fallida limpiaria el
 * EntityManager compartido del request y la venta reventaria aunque el error se ataje.
 * <p>
 * Solo devuelve filas activas. La descripcion es "producto - presentacion", para el mensaje de rechazo.
 */
@Component
public class PrecioClienteFuente {

    private static final String SELECT =
            "select pc.precio_id, pc.cliente_id, concat_ws(' - ', nullif(trim(prod.descripcion), ''), nullif(trim(pre.descripcion), '')) as descripcion " +
            "from productos.precio_cliente pc " +
            "left join productos.precio_por_sucursal pps on pps.id = pc.precio_id " +
            "left join productos.presentacion pre on pre.id = pps.presentacion_id " +
            "left join productos.producto prod on prod.id = pre.producto_id " +
            "where pc.activo = true and pc.precio_id is not null and pc.cliente_id is not null";

    private final NamedParameterJdbcTemplate jdbc;

    public PrecioClienteFuente(JdbcTemplate jdbcTemplate) {
        this.jdbc = new NamedParameterJdbcTemplate(jdbcTemplate);
    }

    public List<Reserva> porPrecios(Collection<Long> precioIds) {
        if (precioIds == null || precioIds.isEmpty()) return Collections.emptyList();
        return jdbc.query(SELECT + " and pc.precio_id in (:ids)",
                new MapSqlParameterSource("ids", precioIds), PrecioClienteFuente::reserva);
    }

    public List<Reserva> todasActivas() {
        return jdbc.query(SELECT, new MapSqlParameterSource(), PrecioClienteFuente::reserva);
    }

    private static Reserva reserva(ResultSet rs, int n) throws SQLException {
        return new Reserva(rs.getLong("precio_id"), rs.getLong("cliente_id"), rs.getString("descripcion"));
    }

    public static final class Reserva {
        private final Long precioId;
        private final Long clienteId;
        private final String descripcion;

        public Reserva(Long precioId, Long clienteId, String descripcion) {
            this.precioId = precioId;
            this.clienteId = clienteId;
            this.descripcion = descripcion;
        }

        public Long getPrecioId() { return precioId; }
        public Long getClienteId() { return clienteId; }
        public String getDescripcion() { return descripcion; }
    }
}
