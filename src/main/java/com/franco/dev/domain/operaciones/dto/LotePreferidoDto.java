package com.franco.dev.domain.operaciones.dto;

import com.franco.dev.domain.operaciones.enums.OrigenAsignacionLote;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Lote que el cajero eligió a mano para un ítem de venta, con la cantidad que quiere sacar de ahí.
 *
 * Es una preferencia, no una orden: FEFO la recorta al saldo real del lote y completa el faltante
 * con otros lotes. Ver {@code LoteFefoService.asignarConPreferencia}.
 *
 * La cantidad viaja EN UNIDADES BASE, que es la unidad en la que el cajero ve y elige en el
 * selector del POS, y también en la que razona FEFO. No hay conversión en el medio.
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class LotePreferidoDto {
    private Long loteId;
    private Double cantidad;
    /** Cómo llegó el lote a la venta. Null si el desktop es anterior a #321. */
    private OrigenAsignacionLote origen;
}
