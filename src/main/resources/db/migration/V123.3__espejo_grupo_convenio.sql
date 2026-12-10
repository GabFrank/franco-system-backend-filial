-- =====================================================================
-- Espejo de los grupos de convenio del central (#735)
-- =====================================================================
-- Llegan por replicacion desde el central (MAIN_TO_ALL, central V298.3). La filial solo las lee:
-- el tope de descuento del grupo principal rige en la factura y en la venta por convenio cuando el
-- cliente no tiene tope propio.
--
-- ORDEN DE DESPLIEGUE: esta migracion va ANTES que la V298.3 del central. Una filial sin estas tablas
-- corta toda su replicacion entrante apenas el central las agrega a central_pub ("logical replication
-- target relation does not exist").
--
-- Sin NOT NULL, FK ni UNIQUE: las restricciones viven en el central (publisher). Al leer, principal
-- NULL = no principal y activo NULL = inactivo.
-- =====================================================================
CREATE TABLE IF NOT EXISTS personas.grupo_convenio (
    id                        BIGSERIAL PRIMARY KEY,
    nombre                    VARCHAR,
    descripcion               VARCHAR,
    descuento_tope_porcentaje NUMERIC(5, 2),
    limite_credito            NUMERIC(18, 2),
    activo                    BOOLEAN,
    usuario_id                BIGINT,
    creado_en                 TIMESTAMP
);

CREATE TABLE IF NOT EXISTS personas.cliente_grupo_convenio (
    id                BIGSERIAL PRIMARY KEY,
    cliente_id        BIGINT,
    grupo_convenio_id BIGINT,
    principal         BOOLEAN,
    usuario_id        BIGINT,
    creado_en         TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_cliente_grupo_convenio_cliente
    ON personas.cliente_grupo_convenio (cliente_id);

COMMENT ON TABLE personas.grupo_convenio IS
    'Grupos de convenio (#735). Llega por replicacion desde el central (MAIN_TO_ALL); la filial solo la lee.';
COMMENT ON TABLE personas.cliente_grupo_convenio IS
    'Pertenencia cliente-grupo de convenio con su principal (#735). Llega por replicacion desde el central (MAIN_TO_ALL); la filial solo la lee.';
