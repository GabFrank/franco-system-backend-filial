-- =====================================================================
-- precio_cliente: espejo de los precios reservados para clientes
-- =====================================================================
-- QUE PROBLEMA RESUELVE
--
-- Un precio de una presentacion (por ejemplo UNIDAD a 10.000 en vez de 18.000) se puede
-- reservar para uno o mas clientes. El POS lo carga como cualquier otro, pero la venta solo se
-- guarda si es por convenio o con factura a un cliente habilitado (PrecioReservadoValidador, que
-- la lee por JDBC con PrecioClienteFuente). Un precio sin filas activas aca es global, como todos
-- los que existian antes. Ver central:docs/manuales-implementacion/productos/SPEC-PRECIO-RESERVADO-CLIENTE.md
--
-- ORDEN DE DESPLIEGUE --- ⚠️ ESTA VA ANTES QUE LA DEL CENTRAL (V291.3)
--
-- Es MAIN_TO_ALL. Una vez que el central la agrega a central_pub, una filial SIN esta tabla corta
-- TODA su replicacion entrante (el apply worker cae en bucle con "logical replication target
-- relation does not exist") a la primera reserva. Por eso se verifica en CADA filial antes de
-- publicarla. Para una filial inalcanzable, este DDL es idempotente y se puede correr a mano.
--
-- ESTE ES EL LADO SUBSCRIBER
--
-- Mismas columnas y tipos que el central, todas nullable. PK en id (la usa el apply para ubicar
-- la fila en UPDATE/DELETE). Sin FK, sin UNIQUE, sin CHECK, sin seed: las restricciones viven en
-- el central. El filial nunca escribe esta tabla.
-- =====================================================================
CREATE TABLE IF NOT EXISTS productos.precio_cliente (
    id          BIGSERIAL PRIMARY KEY,
    precio_id   BIGINT,
    cliente_id  BIGINT,
    activo      BOOLEAN,
    usuario_id  BIGINT,
    creado_en   TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_precio_cliente_precio
    ON productos.precio_cliente (precio_id);

COMMENT ON TABLE productos.precio_cliente IS
    'Clientes habilitados para un precio_por_sucursal reservado. Llega por replicacion desde el central (MAIN_TO_ALL); el filial solo la lee. Un precio sin filas activas es para todos.';
COMMENT ON COLUMN productos.precio_cliente.activo IS
    'Solo TRUE habilita. false o NULL = quitado.';
