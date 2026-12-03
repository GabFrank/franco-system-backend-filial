-- =====================================================================
-- personas.cliente: tope de descuento propio del cliente (espejo de V290.3 del central)
-- =====================================================================
-- Cada cliente puede tener su propio tope de descuento del cobro (en % del total), que pisa al global
-- de configuracion_cobro. Se configura desde el central.
--
-- ORDEN DE DESPLIEGUE --- ⚠️ ESTA VA ANTES QUE LA DEL CENTRAL (V290.3)
--
-- La tabla ya esta en la publicacion (MAIN_TO_ALL). Si el central publica una fila con columnas que
-- esta filial no tiene, el apply falla ("missing replicated columns") y la suscripcion se traba.
-- Agregar columnas NO requiere REFRESH de la suscripcion.
--
-- ESTE ES EL LADO SUBSCRIBER: columna nullable, sin DEFAULT ni CHECK. NULL = rige el global.
-- =====================================================================
ALTER TABLE personas.cliente ADD COLUMN IF NOT EXISTS descuento_tope_porcentaje NUMERIC(6, 2);

COMMENT ON COLUMN personas.cliente.descuento_tope_porcentaje IS
    'Tope de descuento propio del cliente en % del total; NULL = rige el global.';
