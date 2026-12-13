# Plan #310 — reintentar el 0100 «Error inesperado» de SIFEN

Issue: filial #310. Rama: `fix/sifen-reintento-0100` (desde `develop`).

## Diagnóstico (13/12, bodega, solo lectura)

- 1486 facturas `RECHAZADO` con **0100** («Error inesperado» / «Error Inesperado(PKI).») desde marzo, en ráfagas:
  700 en marzo, 456 en octubre, 54 en diciembre. Unos 61 millones de Gs, casi todo consumidor final.
- Muestra de 149 (una de cada diez) consultada por CDC: las 149 dan **0420**, no existen en SIFEN. El 0100 es una falla
  de SIFEN, no del documento, y nadie lo reintenta.
- Es el único rechazo transitorio de los últimos 60 días: los 0160 de facturas son de contenido («Otro», «LEE» en el
  nombre) y reintentarlos da lo mismo.

## Decisión de Franco (13/12)

- Reintento automático **solo dentro de las 72 h** de firmado: pasado ese plazo la DNIT lo considera transmisión
  extemporánea, con posible sanción.
- Las 1486 históricas no se tocan hasta consultarlo con el contador. Queda la lista (query abajo).

## Cambio

`SifenSchedulerService.reintentarErroresTransitorios()`, paso nuevo antes de `crearYEnviarLotes`: los DE propios
`RECHAZADO` con 0100, creados hace menos de **70 h** (margen de 2 h sobre las 72) y cuyo último resultado de SIFEN
(`fechaRecepcionSifen`) tiene más de **30 min**, vuelven a `PENDIENTE` sin lote. El mismo paso 1 los manda en un lote
nuevo, con el XML original (misma fecha de firma).

- Tope: la ventana de 70 h. Si SIFEN sigue con 0100, como mucho un intento cada 30 min (≤ 140 por DE).
- Si SIFEN sí lo tenía, el reenvío da 1001 y lo corrige la revisión de duplicados (#309).
- Reusa `findRechazadosConCodigo` (#309). Sin migraciones ni columnas.

## Tests

`SifenSchedulerServiceReintentoTest`: vuelve a `PENDIENTE` el propio reciente; no toca los de más de 70 h, los
recién rechazados (< 30 min), los ajenos ni los de otro código.

## Pruebas de runtime

Filial local con SIFEN PROD y una factura nueva de la 24 cuyo DE se marca a mano `RECHAZADO` 0100: en la vuelta
tiene que salir en un lote nuevo y volver `APROBADO`. Después se cancela en SIFEN y se reserva el número en la filial 24
de producción, como en #307.

## Replicación y piezas

`documento_electronico` sube al central por `filial{N}_pub`. Central, desktop, mobile y PWA: N/A.

## Históricas (no se ejecuta)

```sql
select d.sucursal_id, d.cdc, d.creado_en, f.numero_factura, f.total_final
from financiero.documento_electronico d join financiero.factura_legal f on f.id = d.factura_legal_id
 and f.sucursal_id = d.sucursal_id
where d.estado = 'RECHAZADO' and d.codigo_respuesta_sifen = '0100' order by d.creado_en;
```

## Auditoría del diff y prueba (13/12)

- Auditoría: sin defectos. El reenvío usa `xml_original` (misma `dFecFirma`, mismo CDC); los fallos de lote dejan el DE
  `EN_LOTE` (los toma `procesarLotesAtrasados`), así que no entran acá. Riesgo bajo anotado en el código: la ventana usa
  `creadoEn` del DE, que hoy es la firma más milisegundos.
- Prueba con SIFEN PROD desde local (1 lote enviado): la factura de prueba del 13/12 (cancelada en SIFEN) marcada
  `RECHAZADO` 0100 → `PENDIENTE` → lote nuevo → SIFEN la rechaza como duplicada → la revisión de #309 la deja
  `CANCELADO`. No probado: un reenvío que termine aprobado (pediría emitir una factura nueva); es el envío de siempre.
