-- =====================================================================
-- movimiento_stock_lote.origen_asignacion: quien decidio el lote de una venta (#321)
-- =====================================================================
-- ELEGIDO | SUGERIDO | UNICO | AUTOMATICO | COMPLETADO (ver OrigenAsignacionLote).
-- NULL = fila anterior a la columna, desktop viejo o movimiento que no es venta. Sin backfill.
-- Sin CHECK: las compras y transferencias bajan del central y aca la filial es SUBSCRIBER.
--
-- ORDEN DE DESPLIEGUE --- ⚠️ ESTA VA DESPUES DEL CENTRAL (V307.3)
--
-- La tabla SUBE al central (filial<N>_pub, sin lista de columnas): en cuanto esta filial tenga la
-- columna y venda un producto con lote la publica, y un central sin ella deja la suscripcion en
-- crash-loop ("missing replicated column"). Mismo caso que V125.1. Como la filial se actualiza sola,
-- NO MERGEAR hasta que el central de ese canal este desplegado.
--
-- La bajada no se toca: V307.3 deja al central sin publicar esta columna hacia las filiales.
-- =====================================================================
ALTER TABLE operaciones.movimiento_stock_lote ADD COLUMN IF NOT EXISTS origen_asignacion VARCHAR(20);

COMMENT ON COLUMN operaciones.movimiento_stock_lote.origen_asignacion IS
    'Quien decidio el lote de la venta: ELEGIDO, SUGERIDO, UNICO, AUTOMATICO o COMPLETADO. NULL = sin dato.';
