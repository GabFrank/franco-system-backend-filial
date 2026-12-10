-- =====================================================================
-- #159 del central: financiero.movimiento_personas sale de la publicacion de subida
-- =====================================================================
-- QUE PROBLEMA RESUELVE
--
-- movimiento_personas esta en la publicacion de subida de la filial (BRANCH_TO_MAIN), pero nadie
-- la escribe: la venta a credito de la filial armaba el objeto y nunca lo guardaba (bloque borrado
-- en este release) y en el central nadie la lee. Es el primer paso de la estrategia de 2 versiones:
-- el DROP de la tabla va en un release posterior y necesita que ya no este publicada. La tabla y
-- sus filas quedan como estan.
--
-- ORDEN: va DESPUES de la V297.1 del central de este canal, que la deshabilita en
-- configuraciones.replication_table. Si el central todavia la tiene habilitada, su sync de
-- publicaciones la vuelve a agregar y esta migracion no se vuelve a correr (queda publicada y sin
-- filas: no hace dano, pero hay que sacarla a mano antes del DROP).
--
-- La publicacion de subida se reconoce como en V115.3 y V121.1: publica operaciones.venta y no
-- empieza con 'central_'. IDEMPOTENTE.
--
-- Solo se saca si la publicacion la nombra (pg_publication_rel). Si le llega por FOR TABLES IN
-- SCHEMA, DROP TABLE no aplica: queda un WARNING.
--
-- ERRORES: cualquier error al sacarla (lock_timeout vencido, permiso, otro) deja un WARNING y la
-- migracion sigue. Abortar dejaria la filial reintentando el arranque cada 15 min (check-update);
-- la tabla publicada es el estado de hoy y se saca a mano:
-- ALTER PUBLICATION <pub> DROP TABLE financiero.movimiento_personas.
--
-- REFRESH: no hace falta. El publisher deja de mandar la tabla; la suscripcion del central la saca
-- de pg_subscription_rel en su proximo REFRESH.
--
-- Reversible: ALTER PUBLICATION <pub> ADD TABLE financiero.movimiento_personas y REFRESH PUBLICATION
-- de la suscripcion del central.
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
            SELECT 1 FROM pg_publication_rel r JOIN pg_publication p ON p.oid = r.prpubid
            WHERE p.pubname = v_pub AND r.prrelid = to_regclass('financiero.movimiento_personas')
        ) THEN
            IF EXISTS (
                SELECT 1 FROM pg_publication_tables x
                WHERE x.pubname = v_pub AND x.schemaname = 'financiero' AND x.tablename = 'movimiento_personas'
            ) THEN
                RAISE WARNING 'financiero.movimiento_personas llega a % por schema, no se puede sacar sola (#159). Revisar a mano.', v_pub;
            ELSE
                RAISE NOTICE 'financiero.movimiento_personas no esta en %', v_pub;
            END IF;
            CONTINUE;
        END IF;
        BEGIN
            EXECUTE format('ALTER PUBLICATION %I DROP TABLE financiero.movimiento_personas', v_pub);
            RAISE NOTICE 'financiero.movimiento_personas sacada de % (#159)', v_pub;
        EXCEPTION WHEN OTHERS THEN
            RAISE WARNING 'No se pudo sacar financiero.movimiento_personas de % (#159): %. Sacarla a mano.', v_pub, SQLERRM;
        END;
    END LOOP;

    IF NOT v_hay_subida THEN
        RAISE NOTICE 'No se encontro publicacion de subida - se omite (replicacion no configurada todavia)';
    END IF;
END $$;
