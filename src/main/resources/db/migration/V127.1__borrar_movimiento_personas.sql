-- #159 del central, segunda y ultima version: borra financiero.movimiento_personas de la filial.
--
-- El codigo de la filial nunca guardo filas en ella (26/12/2026: 0 en las 22 revisadas) y la V122.1
-- ya la saco de la publicacion de subida. El historial esta en el central, en
-- financiero.movimiento_personas_archivo (V312.1).
--
-- ORDEN: DESPUES de la V312.1 del central de este canal. Un central anterior todavia nombra la
-- tabla en AlineacionIdsFilialService y fallaria al alinear los ids de esta filial.
--
-- El DROP la saca solo de cualquier publicacion, tambien de las viejas filial<N>pub (FOR ALL TABLES,
-- sin suscriptor) que quedan en bodega.
--
-- ERRORES: si tiene filas o un lock no llega en 10 s o hay un deadlock (las FK bloquean tambien personas.persona y
-- personas.usuario), queda un WARNING, la tabla sigue y la filial arranca igual. Abortar haria que
-- check-update reintente el arranque cada 15 min por una limpieza.
--
-- ROLLBACK: un JAR anterior funciona, ya no tiene la entidad.

DO $$
BEGIN
    IF to_regclass('financiero.movimiento_personas') IS NULL THEN
        RAISE NOTICE 'financiero.movimiento_personas no existe, nada que borrar (#159)';
        RETURN;
    END IF;

    SET LOCAL lock_timeout = '10s';
    LOCK TABLE financiero.movimiento_personas IN ACCESS EXCLUSIVE MODE;

    IF EXISTS (SELECT 1 FROM financiero.movimiento_personas) THEN
        RAISE WARNING 'financiero.movimiento_personas tiene filas y no se borra (#159). Revisar a mano.';
        RETURN;
    END IF;

    DROP TABLE financiero.movimiento_personas;
    DROP SEQUENCE IF EXISTS financiero.movimiento_personas_id_seq;
    DROP TYPE IF EXISTS financiero.tipo_movimiento_personas;
    RAISE NOTICE 'financiero.movimiento_personas borrada (#159)';
EXCEPTION WHEN lock_not_available OR deadlock_detected THEN
    RAISE WARNING 'No se pudo borrar financiero.movimiento_personas (#159): %. Borrarla a mano.', SQLERRM;
END $$;
