# Plan #311 — las facturas a crédito rechazadas con 1552

Issue: filial #311. Rama: `fix/sifen-credito-forma-pago` (desde `develop`).

## Diagnóstico (13/12, bodega, solo lectura)

- Toda factura electrónica a crédito se rechaza. Las 11 desde 12/2025: 8 con **1552** «El grupo de campos que
  describen la forma de pago de la operación al contado o del monto de la entrega inicial no requerida», 3 con 0160.
- `SifenService.construirDatosItems` arma siempre `gPaConEIni` (efectivo por el total), también con `iCondOpe = 2`.
  A crédito ese grupo solo va para una entrega inicial, que el filial no registra.
- jsifenlib ya lo resuelve: con crédito, sin `dMonEnt` y con la lista en `null`, no escribe el grupo
  (`TgCamCond.setupSOAPElements`).
- Los 3 con 0160 («'Otro' is not a valid value…», `dNomRec` «LUI»/«15») son el receptor extranjero (#134), ya
  arreglado en `develop` y todavía no en stable. Fuera de este cambio.

## Cambio

En `construirDatosItems`, a crédito no se asigna `gPaConEIniList`. `gPagCred` sigue igual (plazo «30 días»). Sin
cambios en la librería ni migraciones.

## Tests

`SifenGenerarXmlTest`: a crédito el XML no tiene `<gPaConEIni>` y sí `dPlazoCre` (falla con el código anterior); al
contado sigue el pago en efectivo.

## Prueba de runtime

Factura a crédito real de la 24 contra SIFEN PROD, como en #307: reservar el número en la filial 24 de producción,
emitirla desde el filial local, ver que SIFEN la aprueba, cancelarla en SIFEN e insertar la cancelada en la 24.

## Replicación y piezas

Sin datos nuevos. Central, desktop, mobile y PWA: N/A.

## Históricas

Las 8 rechazadas con 1552 no se reenvían: son de 07/2026 a 12/2026, fuera de las 72 h (mismo criterio que #310).

## Prueba real y auditoría (13/12)

- Factura a crédito 38177 de la sucursal 24 (11.000 Gs), emitida desde el filial local con este cambio: el XML lleva
  `gCamCond` solo con `gPagCred` (plazo «30 días»). Lote a SIFEN PROD → **0260 Aprobado**. Cancelada en SIFEN (evento
  0600) e insertada cancelada en la filial 24 de producción (factura 53871, DE 53718), con el número reservado.
- Auditoría del diff: sin defectos. El parser de jsifenlib deja la lista nula si el XML no trae el grupo (el reenvío
  desde `xml_original` no falla). Anterior al cambio: en crédito en moneda extranjera `setcMoneCuo`/`setdDMoneCuo` no
  existen en el `TgPagCred` de la librería y la moneda de la cuota no se escribe; no se probó una factura así.
