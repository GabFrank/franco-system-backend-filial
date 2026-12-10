-- =====================================================================
-- venta_item.combo_id: de que combo salio cada item (espejo del central V300.1)
-- =====================================================================
-- NULL = item suelto. combo_cantidad: cuantos combos de ese tipo tiene la venta (el conteo de
-- canastas vendidas no depende de la receta, que puede cambiar).
-- El PDV lo manda cuando carga un combo por su codigo.
--
-- ORDEN DE DESPLIEGUE --- ⚠️ ESTA VA DESPUES DEL CENTRAL (V300.1)
--
-- venta_item SUBE al central (filial<N>_pub, sin lista de columnas): en cuanto esta filial tenga la
-- columna la publica, y un central sin ella deja la suscripcion en crash-loop ("missing replicated
-- column"). Mismo caso que V110.5.
--
-- SIN FK: combo llega del central por replica; una FK frenaria su borrado replicado.
-- =====================================================================
ALTER TABLE operaciones.venta_item ADD COLUMN IF NOT EXISTS combo_id BIGINT;
ALTER TABLE operaciones.venta_item ADD COLUMN IF NOT EXISTS combo_cantidad INTEGER;

COMMENT ON COLUMN operaciones.venta_item.combo_id IS
    'Combo (productos.combo) con el que el PDV cargo este item. NULL = item suelto. Sin FK.';
COMMENT ON COLUMN operaciones.venta_item.combo_cantidad IS
    'Cuantos combos cargo el PDV en esta venta (igual en cada linea del combo). Cuenta canastas aunque la receta cambie.';
