# #312 — DE trabados en EN_LOTE con el lote vencido

## Diagnóstico (bodega, 13/12, solo lectura)

26 DE en `EN_LOTE` con más de 2 h, en dos grupos:

| Grupo | DE | Lote | Qué contestó SIFEN |
|---|---|---|---|
| A | 17 (suc. 1, 21, 10, 20, 6, 18; jul–nov) | 7 lotes `ERROR_PERMANENTE` | **0364**: «la consulta del lote contempla hasta 48 h; después consultar cada CDC» |
| B | 9 (suc. 1 y 23, 11/12) | 3 lotes `EN_PROCESO`, 47–66 consultas | 0361 «en procesamiento» |

Los 7 lotes `ERROR_PERMANENTE` de bodega son todos 0364.

- **Grupo B.** Los 3 lotes se mandaron el 11/12 entre las 14:42 y las 16:40. A las 48 h SIFEN deja de dar 0361 y contesta 0364, así que caen en el grupo A solos. No hace falta nada aparte.
- **Causa del grupo A.**
  - `SifenService.consultarLote` manda el 0364 por el `default`: deja el lote `ERROR_PERMANENTE` y no toca los DE.
  - Ningún paso del scheduler vuelve a mirar un DE `EN_LOTE` cuyo lote ya no está `EN_PROCESO`.
  - `procesarLotesAtrasados` toma solo `PENDIENTE_ENVIO` / `ERROR_ENVIO` / `ERROR_RED`, y `consultarLotesPendientes` solo `EN_PROCESO`.

## Cambio

Lo que SIFEN pide: consultar cada CDC. `consultarDE` ya resuelve un DE `EN_LOTE` según la respuesta:

| Respuesta | Resultado |
|---|---|
| 0422 con «Aprobado» | `APROBADO` 0260, o `CANCELADO` si hay evento |
| 0422 con «Rechazado» | `RECHAZADO` |
| 0420 / 0421 | `RECHAZADO` con ese código |

Falta quien lo llame.

1. `DocumentoElectronicoRepository`: `findByEstadoAndLoteDeEstadoOrderByIdAsc(EstadoDE, EstadoLoteDE)`.
2. `DocumentoElectronicoService.findEnLoteConLoteEn(EstadoLoteDE)`.
3. `SifenSchedulerService.revisarLotesVencidos()`, como paso 5 después de `revisarDuplicados`. Mismo molde que #309:
   - toma los DE `EN_LOTE` con lote `ERROR_PERMANENTE`;
   - filtra los propios con CDC (`esPropioDeEstaFilial`) cuyo lote se creó hace más de 48 h;
   - ordena por `actualizadoEn` ascendente y después corta en 50 por vuelta;
   - llama a `consultarDE(cdc)`;
   - si el DE sigue `EN_LOTE` después de la consulta, se le guarda `mensajeRespuestaSifen = "Consulta por CDC: <cod> <msg>"`. Eso actualiza `actualizadoEn` y lo manda al final de la cola;
   - una `RuntimeException` corta hasta la vuelta siguiente.

No se toca el estado del lote: queda `ERROR_PERMANENTE`, que es lo que es.

### Fuera de alcance

- Un DE que vuelva 0420 queda `RECHAZADO` 0420 y no se reenvía. A las 48 h de mandado el lote le queda poco de la ventana de 72 h, y en el histórico ya está vencido. Mismo criterio que #310: los viejos esperan al contador.
- Si SIFEN contestara un código fuera de 0420/0421/0422, o un 0422 sin `dEstRes` ni protocolo, el DE sigue `EN_LOTE`. Se vuelve a consultar, pero rota al final de la cola y no tapa a los demás.
- **Lote de más de 48 h (auditoría).** `consultarLote` también deja `ERROR_PERMANENTE` ante cualquier código inesperado, no solo el 0364. Si un lote joven se consultara por CDC mientras SIFEN todavía lo procesa, la respuesta sería 0420 y se perdería un DE válido. Con 48 h, SIFEN ya dejó de procesarlo.
- **Lotes `PROCESADO_CON_ERRORES` con DE sin resultado individual.** `procesarRespuestaLoteConcluido` los deja `EN_LOTE` a propósito. En bodega hoy hay 0; queda fuera.

## Efecto al desplegar

En bodega, cada filial consulta sus DE del grupo A en la primera vuelta (17 en total) y los del grupo B cuando sus lotes den 0364.

## Pruebas

- **Unitarias** (`SifenSchedulerServiceLotesVencidosTest`):
  - solo consulta DE propios con lote `ERROR_PERMANENTE` y CDC;
  - el tope de 50 va después del filtro;
  - el corte que se pide a la query es de 48 h (el filtro en sí lo prueba el runtime);
  - un DE que sigue `EN_LOTE` lleva el mensaje de la consulta y no corta la vuelta;
  - una excepción corta la vuelta.
- **Runtime con SIFEN real (solo consultas, sin enviar lotes):**
  - en la base local, un DE aprobado y uno cancelado en SIFEN se pasan a `EN_LOTE` con un lote `ERROR_PERMANENTE`;
  - con el filial levantado y el scheduler activo, tienen que quedar `APROBADO` 0260 y `CANCELADO`;
  - al final se restauran.

## Auditoría del plan (13/12)

Sin defectos bloqueantes. Se tomaron los dos ajustes de severidad media: la antigüedad del lote y la rotación por `actualizadoEn`. El hueco de `PROCESADO_CON_ERRORES` queda anotado como fuera de alcance.

## Implementación y prueba (13/12)

- El filtro de 48 h y el orden van en la query (`loteDe` es LAZY y el paso corre fuera de transacción).
- Build completo: 1240 tests, 0 fallos (5 nuevos).
- Prueba con SIFEN PROD desde local, solo consultas:
  - Preparación: se aparcaron los 30 `PENDIENTE` y el lote `ERROR_ENVIO` para que el scheduler no enviara nada.
  - En `EN_LOTE` con lote `ERROR_PERMANENTE` de 3 días:
    - DE 15546 (aprobado en SIFEN) → `APROBADO` 0260;
    - DE 1111598 (factura 38177, cancelada) → `CANCELADO`.
  - En `EN_LOTE` con lote `ERROR_PERMANENTE` de 1 h:
    - DE 15545 → no se consultó.
  - Arranque y resultado: Spring arrancó (la query derivada es válida) y no se creó ningún lote.
  - Datos locales restaurados.
- No probado en runtime: el DE que sigue `EN_LOTE` tras la consulta (pide una respuesta de SIFEN que no se puede provocar). Lo cubre el test unitario.

## Auditoría del diff (13/12)

- **Media, corregido.** La rotación dependía de `@UpdateTimestamp`. Con el mismo mensaje que la vuelta anterior, Hibernate no escribe y el DE no se movía. Ahora se fija `actualizadoEn` a mano; el test cubre el caso con un mensaje repetido.
- **Baja, se acepta.** Hasta 50 consultas seguidas (con los reintentos de `consultarDE`) alargan la vuelta del scheduler. En bodega son 17 DE una sola vez.
