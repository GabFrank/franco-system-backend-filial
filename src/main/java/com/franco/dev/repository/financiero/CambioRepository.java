package com.franco.dev.repository.financiero;

import com.franco.dev.domain.financiero.Cambio;
import com.franco.dev.domain.financiero.Moneda;
import com.franco.dev.repository.HelperRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface CambioRepository extends HelperRepository<Cambio, Long> {

    default Class<Cambio> getEntityClass() {
        return Cambio.class;
    }

    @Query(value = "select * from financiero.cambio c " +
            "where c.moneda_id = ?1 order by creado_en desc limit 1", nativeQuery = true)
    public Cambio findLastByCambioId(Long id);

    /** El mismo criterio que {@link #findLastByCambioId} mirando hacia atras. Igual que en el central. */
    @Query(value = "select * from financiero.cambio c " +
            "where c.moneda_id = ?1 and c.creado_en <= ?2 order by c.creado_en desc limit 1", nativeQuery = true)
    Cambio findUltimoHasta(Long monedaId, java.time.LocalDateTime instante);

}