-- =====================================================================
-- #165 del central: financiero.movimiento_caja deja de subir al central
-- =====================================================================
-- QUE PROBLEMA RESUELVE
--
-- movimiento_caja subia al central por la publicacion de subida de la filial (BRANCH_TO_MAIN), pero
-- en el central nadie la lee. Y desde #245 la filial solo escribe las filas de respaldo de un conteo
-- sin billetes, que lee ella misma (PdvCajaService.aplicarTotales*DesdeMovimientos). Aca se la saca
-- de la publicacion. La tabla y sus filas quedan como estan.
--
-- ORDEN: va DESPUES de la V296.1 del central de este canal, que la deshabilita en
-- configuraciones.replication_table. Si el central todavia la tiene habilitada, su sync de
-- publicaciones la vuelve a agregar y esta migracion no se vuelve a correr.
--
-- La publicacion de subida se reconoce como en V115.3: publica operaciones.venta y no empieza con
-- 'central_' (bodega_filial24_pub, filial1_pub, filial_farmacia_5_pub...). IDEMPOTENTE.
--
-- ERRORES: si vence el lock_timeout (el ALTER toma ShareUpdateExclusiveLock: choca con VACUUM o
-- ANALYZE, no con las ventas) o falta el permiso, queda un WARNING y la migracion sigue. Abortar
-- dejaria la filial reintentando el arranque cada 15 min (check-update); la tabla publicada es el
-- estado de hoy y se saca a mano: ALTER PUBLICATION <pub> DROP TABLE financiero.movimiento_caja.
--
-- REFRESH: no hace falta. El publisher deja de mandar la tabla; la suscripcion del central la saca
-- de pg_subscription_rel en su proximo REFRESH.
--
-- Reversible: ALTER PUBLICATION <pub> ADD TABLE financiero.movimiento_caja WHERE (sucursal_id = N)
-- y REFRESH PUBLICATION de la suscripcion del central.
-- =====================================================================
SET LOCAL lock_timeout = '10s';

DO $$
DECLARE
    v_pub TEXT;
    v_hay_subida BOOLEAN := false;
BEGIN
    FOR v_pub IN
        SELECT DISTINCT pt.pubname
        FROM pg_publication_tables pt
        JOIN pg_publication p ON p.pubname = pt.pubname
        WHERE pt.schemaname = 'operaciones'
          AND pt.tablename  = 'venta'
          AND pt.pubname NOT LIKE 'central\_%'
          AND NOT p.puballtables
        ORDER BY pt.pubname
    LOOP
        v_hay_subida := true;
        IF NOT EXISTS (
            SELECT 1 FROM pg_publication_tables x
            WHERE x.pubname = v_pub AND x.schemaname = 'financiero' AND x.tablename = 'movimiento_caja'
        ) THEN
            RAISE NOTICE 'financiero.movimiento_caja no esta en %', v_pub;
            CONTINUE;
        END IF;
        BEGIN
            EXECUTE format('ALTER PUBLICATION %I DROP TABLE financiero.movimiento_caja', v_pub);
            RAISE NOTICE 'financiero.movimiento_caja sacada de % (#165)', v_pub;
        EXCEPTION WHEN lock_not_available OR insufficient_privilege THEN
            RAISE WARNING 'No se pudo sacar financiero.movimiento_caja de % (#165): %. Sacarla a mano.', v_pub, SQLERRM;
        END;
    END LOOP;

    IF NOT v_hay_subida THEN
        RAISE NOTICE 'No se encontro publicacion de subida - se omite (replicacion no configurada todavia)';
    END IF;
END $$;
