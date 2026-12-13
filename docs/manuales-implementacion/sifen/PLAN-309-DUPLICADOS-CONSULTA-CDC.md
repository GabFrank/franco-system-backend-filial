# Plan #309 — facturas aprobadas en SIFEN que quedan RECHAZADO por 1001/1002

Issue: filial #309. Rama: `fix/sifen-duplicado-consulta-cdc` (desde `develop`).

## Diagnóstico (13/12, bodega)

- `documento_electronico` en `RECHAZADO` con código **1001** («CDC duplicado») o **1002** («Documento electrónico
  duplicado»): 171 + 150 desde 2025-10, 13 + 2 en los últimos 7 días, en 10 sucursales. Un CDC por fila (321 filas,
  321 CDC distintos).
- Consultados por CDC en SIFEN los 15 de los últimos 7 días: los 15 responden **0422 CDC encontrado**, con
  `dProtAut` y sin evento de cancelación. Están aprobados en SIFEN.
- Cómo pasa: el mismo DE vuelve a salir en un lote (reintento de un lote en `ERROR_ENVIO`/`ERROR_RED` que SIFEN sí
  había recibido, o `reprocesarDocumentosConFechaAdelantada`). SIFEN rechaza ese segundo envío porque ya tiene el CDC,
  y `procesarRespuestaLoteConcluido` pisa el estado con `RECHAZADO`. Los reenvíos tienen varias causas; en vez de
  perseguir cada una, el estado se corrige con lo que dice SIFEN del CDC.

## Qué ya existe

`SifenService.consultarDE(cdc)` (`REQUIRES_NEW`, con reintentos) consulta el CDC y:

- **0422** → `actualizarEstadoDesdeRespuesta`: con `dProtAut` válido infiere «Aprobado» y pasa el DE a `APROBADO`
  (también desde `RECHAZADO`). Después `procesarEventosAsociados` lo pasa a `CANCELADO` si hay cancelación aprobada.
- **0420/0421** → `RECHAZADO` con ese código.

Falta quien lo llame para los duplicados.

## Auditoría del plan (paso 5)

- **Bucle (eje A/B, alto).** El plan decía que un DE sale del filtro al quedar `RECHAZADO` con 0420/0421. Falso:
  `actualizarEstadoDENoEncontrado` (`SifenService.java:620-623`) solo toca DE `APROBADO`, `EN_LOTE` o `CANCELADO`; un
  `RECHAZADO` 1001 queda igual. Lo mismo con la rama `default` y con un 0422 sin `dProtAut`. Se consultaría para
  siempre y, por el orden por id, 50 trabados taparían al resto. Resuelto en el punto 1: toda respuesta de SIFEN le
  saca el 1001/1002.
- **Vuelta lenta (eje A/B).** Con SIFEN caído, cada consulta hace 3 intentos con espera: 50 por vuelta bloquearían el
  envío de lotes varios minutos. Resuelto: el primer error corta la revisión hasta la vuelta siguiente.
- **Código ajeno (eje B).** Si la respuesta trae un evento (nominación o cancelación), `extractGResProcValue` toma el
  `gResProc` del evento (0600). Resuelto en el punto 3: al pasar a `APROBADO` por consulta, el código es siempre 0260.
- **Sin cambios:** el contenido no puede diferir bajo el mismo CDC salvo en `reconstruirDEDesdeFactura` (solo sin
  `xml_original`), que conserva el CDC; `findByCdc` solo ve propios porque `esPropioDeEstaFilial` filtra antes; el
  reseteo a `PENDIENTE` del reproceso borra el 1001 original (queda fuera de este trabajo).

## Cambio

1. **`SifenSchedulerService`: un paso nuevo en `procesarLotesAutomaticamente`**, después de `consultarLotesPendientes`
   y fuera de su transacción: `revisarDuplicados()` busca los DE propios (`esPropioDeEstaFilial`) en `RECHAZADO` con
   código 1001 o 1002, hasta 50 por vuelta y los más viejos primero, y para cada uno:
   - llama a `sifenService.consultarDE(cdc)` (`REQUIRES_NEW`): con 0422 y protocolo el DE queda `APROBADO` (o
     `CANCELADO` si hay cancelación aprobada);
   - si después sigue `RECHAZADO` con 1001/1002 (SIFEN respondió 0420, 0421, otro código o 0422 sin aprobación), le
     pone el código y el mensaje de esa respuesta, con el prefijo «Consulta por CDC:». Sale del filtro y queda a la
     vista por qué;
   - ante una excepción corta la revisión hasta la vuelta siguiente.
   Corrige los nuevos en la vuelta siguiente (≤ 5 min) y los 321 históricos en las primeras vueltas, sin script.
2. **`DocumentoElectronicoRepository`**: `findTop50ByEstadoAndCodigoRespuestaSifenInOrderByIdAsc`.
3. **`SifenService.actualizarEstadoDesdeRespuesta`** (su único llamador es la consulta por CDC): cuando pasa a
   `APROBADO`, el código es **0260** «Aprobado», no el `gResProc` que traiga la respuesta (que, si lo hay, es de un
   evento).

## Tests

- `SifenSchedulerServiceDuplicadosTest` (Mockito, como `SifenSchedulerServiceGuardaTest`): consulta solo los propios
  con 1001/1002; si después de consultar sigue con 1001 le pone el código de la respuesta; una excepción corta la
  vuelta; sin duplicados no consulta.
- `SifenService`: con la respuesta real de SIFEN (la del 13/12, recortada) un DE `RECHAZADO` 1001 queda `APROBADO`
  con código 0260; con `respuesta_de_con_nominacion.xml` también 0260 y no 0600. Fallan con el código actual.
- `./mvnw clean verify -B -DskipFlyway=true`.

## Migraciones y datos nuevos

N/A: sin migraciones ni columnas. La corrección de los históricos la hace el propio scheduler en cada filial.

## Replicación y piezas

`documento_electronico` sube del filial al central por `filial{N}_pub`: el central ve los cambios sin tocar nada.
Central, desktop, mobile y PWA: N/A.

## Pruebas de runtime

Filial local con SIFEN PROD y scheduler habilitado **solo** con este paso, sobre una copia local de un DE real
`RECHAZADO` 1001 de bodega: tiene que quedar `APROBADO` 0260. Solo consulta a SIFEN (lectura); no envía nada.
Cuidado: la base local `general` tiene ~60 DE pendientes que el scheduler mandaría; para la prueba, el paso se llama
directo y el resto del ciclo queda apagado.

## Qué queda sin verificar

- La causa de cada reenvío: queda cubierta por el resultado, no corregida en el origen.
- Que ningún 1001/1002 corresponda a otro documento distinto con el mismo número: el CDC incluye el número y la
  fecha, y SIFEN devuelve el DE completo; si el contenido no coincide, `consultarDE` igual lo daría por aprobado.

## Auditoría del diff (paso 8)

- **Tope antes del filtro (media).** `findTop50` cortaba antes de descartar los ajenos (otra sucursal, sin factura):
  50 ajenos viejos tapaban a los propios para siempre. Ahora la consulta trae todos y el tope de 50 va después del
  filtro. Test `losAjenosNoTapanALosPropiosYElTopeEsDe50`.
- **Sin cambios (bajas):** un CDC que falle siempre queda primero y corta cada vuelta (no se vio en SIFEN: 0420/0421
  no lanzan); si falla el `save` dentro de `consultarDE` el DE queda `RECHAZADO` con «Consulta por CDC: CDC
  encontrado», visible para revisar a mano.

## Prueba de runtime (13/12)

Filial local con SIFEN PROD, sin lotes pendientes (estacionados y restaurados después; 0 lotes enviados):
21 `RECHAZADO` 1002 viejos de la base local → `RECHAZADO` 0420 «Consulta por CDC: …» (SIFEN no los tiene); un
`APROBADO` marcado a mano como 1001 → `APROBADO` 0260; la factura de prueba del 13/12 (cancelada en SIFEN) marcada
como 1001 → `CANCELADO`.
