package com.franco.dev.repository.productos;

import com.franco.dev.domain.productos.Combo;
import com.franco.dev.repository.HelperRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ComboRepository extends HelperRepository<Combo, Long> {

    default Class<Combo> getEntityClass() {
        return Combo.class;
    }

    /** Combo activo con ese codigo (ya en mayusculas) que vale en la sucursal: todas o listada. */
    @Query(value = "select c.* from productos.combo c " +
            "where upper(c.codigo) = :codigo and c.activo is true " +
            "and (c.todas_sucursales is true or exists (select 1 from productos.combo_sucursal cs " +
            "     where cs.combo_id = c.id and cs.sucursal_id = :sucursalId)) " +
            "order by c.id limit 1", nativeQuery = true)
    Combo findDisponible(@Param("codigo") String codigo, @Param("sucursalId") Long sucursalId);
}
