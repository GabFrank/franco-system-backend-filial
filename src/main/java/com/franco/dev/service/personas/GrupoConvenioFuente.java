package com.franco.dev.service.personas;

import com.franco.dev.domain.personas.GrupoConvenio;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * Lee el grupo principal de un cliente del espejo de grupos de convenio (#735) por JDBC, fuera de Hibernate,
 * como {@code PrecioClienteFuente}: una consulta JPA fallida limpiaria el EntityManager del request y la venta
 * reventaria. Solo cuenta un principal con grupo activo (NULL = no).
 */
@Component
public class GrupoConvenioFuente {

    private static final String PRINCIPAL_ACTIVO =
            "select g.id, g.nombre, g.descuento_tope_porcentaje, g.limite_credito, g.activo " +
            "from personas.cliente_grupo_convenio m " +
            "join personas.grupo_convenio g on g.id = m.grupo_convenio_id " +
            "where m.cliente_id = :clienteId and m.principal = true and g.activo = true " +
            "order by m.id limit 1";

    private final NamedParameterJdbcTemplate jdbc;

    public GrupoConvenioFuente(JdbcTemplate jdbcTemplate) {
        this.jdbc = new NamedParameterJdbcTemplate(jdbcTemplate);
    }

    public Optional<GrupoConvenio> principalActivo(Long clienteId) {
        if (clienteId == null) return Optional.empty();
        List<GrupoConvenio> filas = jdbc.query(PRINCIPAL_ACTIVO, new MapSqlParameterSource("clienteId", clienteId),
                (rs, n) -> new GrupoConvenio(rs.getLong("id"), rs.getString("nombre"),
                        rs.getBigDecimal("descuento_tope_porcentaje"), rs.getBigDecimal("limite_credito"),
                        rs.getBoolean("activo")));
        return filas.stream().findFirst();
    }
}
