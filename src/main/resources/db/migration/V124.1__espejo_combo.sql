-- =====================================================================
-- combo, combo_item, combo_sucursal: espejo de los combos del central
-- =====================================================================
-- QUE PROBLEMA RESUELVE
--
-- Un combo (ej. canasta navidena) es una lista de presentaciones con un codigo. El cajero escribe
-- el codigo en el PDV y la venta se carga con cada item como una linea normal (stock, IVA y
-- factura por item). El central lo administra; la filial solo lo lee con comboPorCodigo.
-- Ver central:docs/manuales-implementacion/productos/PLAN-COMBOS.md
--
-- ORDEN DE DESPLIEGUE --- ⚠️ ESTA VA ANTES QUE LA DEL CENTRAL (V299.1)
--
-- Son MAIN_TO_ALL. Cuando el central las agrega a central_pub, una filial SIN estas tablas corta
-- TODA su replicacion entrante al primer combo. Se verifica en CADA filial antes de publicarlas.
-- Para una filial inalcanzable, este DDL es idempotente y se puede correr a mano.
--
-- ESTE ES EL LADO SUBSCRIBER
--
-- Mismas columnas y tipos que el central, todas nullable. PK en id. Sin FK, sin UNIQUE, sin
-- CHECK: las restricciones viven en el central y un UNIQUE aca podria frenar el apply.
--
-- GUARDA: las entidades Combo/ComboItem existian desde el esquema inicial con otra forma
-- (producto_id, valor_total). Ninguna migracion creo las tablas, pero si alguna base las tuviera
-- con esa forma, IF NOT EXISTS la taparia y la replica fallaria. Se aborta en vez de seguir.
-- =====================================================================
DO $$
BEGIN
    IF to_regclass('productos.combo') IS NOT NULL AND NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'productos' AND table_name = 'combo' AND column_name = 'codigo') THEN
        RAISE EXCEPTION 'productos.combo ya existe con otra forma (sin codigo): revisar a mano antes de migrar';
    END IF;
    IF to_regclass('productos.combo_item') IS NOT NULL AND NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = 'productos' AND table_name = 'combo_item' AND column_name = 'presentacion_id') THEN
        RAISE EXCEPTION 'productos.combo_item ya existe con otra forma (sin presentacion_id): revisar a mano antes de migrar';
    END IF;
END $$;

CREATE TABLE IF NOT EXISTS productos.combo (
    id               BIGSERIAL PRIMARY KEY,
    codigo           VARCHAR,
    descripcion      VARCHAR,
    activo           BOOLEAN,
    todas_sucursales BOOLEAN,
    usuario_id       BIGINT,
    creado_en        TIMESTAMP,
    precio           NUMERIC
);
-- La tabla pudo crearse antes sin el precio (base de prueba): se agrega si falta.
ALTER TABLE productos.combo ADD COLUMN IF NOT EXISTS precio NUMERIC;

CREATE TABLE IF NOT EXISTS productos.combo_item (
    id              BIGSERIAL PRIMARY KEY,
    combo_id        BIGINT,
    presentacion_id BIGINT,
    cantidad        NUMERIC,
    usuario_id      BIGINT,
    creado_en       TIMESTAMP
);

CREATE TABLE IF NOT EXISTS productos.combo_sucursal (
    id          BIGSERIAL PRIMARY KEY,
    combo_id    BIGINT,
    sucursal_id BIGINT
);

CREATE INDEX IF NOT EXISTS idx_combo_codigo_upper ON productos.combo (upper(codigo));
CREATE INDEX IF NOT EXISTS idx_combo_item_combo ON productos.combo_item (combo_id);
CREATE INDEX IF NOT EXISTS idx_combo_sucursal_combo ON productos.combo_sucursal (combo_id, sucursal_id);

COMMENT ON TABLE productos.combo IS
    'Combo (lista de presentaciones con un codigo). Llega por replicacion desde el central (MAIN_TO_ALL); el filial solo la lee.';
COMMENT ON COLUMN productos.combo.todas_sucursales IS
    'TRUE = vale en todas las sucursales; si no, solo en las de combo_sucursal.';
