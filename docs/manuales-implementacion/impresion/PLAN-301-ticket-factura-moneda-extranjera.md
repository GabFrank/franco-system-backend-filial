# Plan #301 — ticket de factura en moneda extranjera: otras monedas y detalle de pagos

Rama `fix/impresion-ticket-factura-moneda-extranjera` (desde `develop`). Una sola pieza: filial.
Sin migración, sin GraphQL, sin datos nuevos.

## Causa

`FacturaLegalGraphQL.printTicket58mmFacturaMonedaExtranjera` (la ruta de toda factura con
`monedaExtranjera` + `tipoCambio`: venta, delivery, reimpresión y `destino != null`) arma «Totales» con
una sola línea y salta a «Liquidacion IVA». El ticket en Gs. (`printTicket58mmFactura`) tiene las tres
líneas Gs./Rs./Us. y el bloque «Detalles» (Pago / Vuelto por moneda y forma de pago,
`PagosTicketAgrupador`). Además, la línea extranjera empieza con `"USD. "` (5 caracteres): 5 + 9 + 9 + 10 =
33 > 32, por eso `310,02` se corta en `310,0` / `2`.

## Fase 1 (única) — `fix(impresion): ...`

Todo en `FacturaLegalGraphQL`:

1. **Extraer del ticket en Gs.**, sin cambiar lo que imprime:
   - `escribirCabeceraTotales(escpos, descuento)` — la línea de títulos (Parcial / Desc. o Aum. / Final).
   - `escribirLineaTotales(escpos, moneda, parcial, ajuste, final)` — una fila con `%-4.4s%9s%9s%10s`
     (el prefijo se recorta a 4: arregla el corte).
   - `escribirDetallesDePago(escpos, venta)` — el bloque «Detalles» tal cual (líneas 1317–1459 de hoy).
   El ticket en Gs. pasa a llamar a los tres; su salida es la misma (las abreviaturas son de 2 letras:
   `Gs. `, `Rs. `, `Us. ` ya medían 4).
2. **Ticket en moneda extranjera**, sección «Totales»:
   - línea de la moneda de la factura con la cotización de la factura (`tipoCambio`, que es
     `venta.cotizacion` cuando la factura va en la moneda de la venta — `MonedaFacturaResolver`), con
     `formatearMonedaExtranjera` como hoy; prefijo = abreviatura de la moneda si es REAL o DOLAR
     (`CodigoIsoMoneda.de`), si no el ISO;
   - línea en Gs. (los montos de la factura ya están en Gs.);
   - las líneas de REAL y DOLAR que no sean la moneda de la factura: si es la moneda de la venta, a
     `venta.cotizacion`; si no, a la del día (`cambioService.findLastValorEnGsByMonedaIdOrDefault`, mismo
     respaldo 1.0 que el ticket en Gs.).
   - después, `escribirDetallesDePago(escpos, venta)` (solo si hay venta con cobro, como en Gs.).

Reimpresión (`reimprimirFacturaLegal`), `saveFacturaLegal` e `imprimirTicketFactura` (venta, delivery,
`destino`) ya pasan por este método: no se tocan.

## Tests (en la misma fase)

`FacturaLegalTicketDestinoTest` (escribe en memoria, sin impresora):

- moneda extranjera USD con venta + cobro: aparecen las líneas `Us.`, `Gs.` y `Rs.` en Totales, el
  bloque `Detalles` con `Rs.` … `(EFE)` y el vuelto; ninguna línea de Totales pasa de 32 caracteres con
  `310,02`.
- el ticket en Gs. sigue imprimiendo lo mismo (test de las tres líneas y Detalles; comparar bytes antes y
  después del refactor con el mismo input).
- revertir el fix y ver fallar el primero.

## Pruebas de runtime

Filial propio (8082, sucursal 24, SIFEN apagado) + desktop `ng serve -c web`, PDV 25 en DOLAR
(`configuracion_moneda_modulo`, receta de la memoria «probar PDV en otra moneda»), usuario MR:
efectivo R$, tarjeta R$, efectivo Gs., mixto Gs.+US$ con vuelto en Gs.; reimpresión desde la lista de
facturas; PDV en Gs. con factura en moneda extranjera (fila FACTURACION). Leer los bytes en una cola de
captura (avisando) y cerrar con una impresión real en `frc-ticket`. Datos de prueba restaurados al final.

## Auditoría del plan (paso 5)

| Hallazgo | Eje | Qué se hace |
|---|---|---|
| El central tiene su propia copia del ticket en moneda extranjera (`FacturaLegalGraphQL` del central, «Totales» ~:1028), usada por la reimpresión del central y `FacturaPrintRouterGraphQL`: queda con el bug | A | Fuera de este PR (una pieza). Se propone issue aparte en el central. La prueba de reimpresión se hace con el desktop en modo local contra el filial 8082, para que pase por este código |
| `CodigoIsoMoneda.de` recibe `Moneda`; el método solo tiene el texto `monedaExtranjera` (viene ISO o denominación) | A | Comparar con `CodigoIsoMoneda.deDenominacion(monedaExtranjera)` contra `CodigoIsoMoneda.de(monedaRs/monedaDs)`; test con `"USD"` y con `"DOLAR"` |
| Factura en una moneda y venta cobrada en otra (FACTURACION en R$, venta en US$): la línea de la moneda de la venta a la cotización del día no cuadra con el pago en Detalles | B | Las líneas «otras» usan `venta.cotizacion` si esa moneda es la de la venta (y la cotización es > 0); si no, la del día. Test propio |
| Una excepción nueva en el ticket no revierte la venta (`saveVenta` la ataja) pero se pierde el ticket | B | El bloque Detalles se mueve tal cual: sus NPE posibles (moneda o denominación nula) ya existen en el ticket en Gs. No se agrega try/catch, para no imprimir en silencio un ticket sin pagos |
| `escribirLineaTotales` tiene que recibir texto ya formateado (Gs. trunca o redondea; las otras `%.2f`) | B | Así se hace |
| Gs. de 8 cifras (`12.345.678`) desborda la columna de 9 | B | Preexistente en el ticket en Gs. (mismas columnas). Queda anotado abajo; no se cambia el formato de esta columna en este fix |
| El test de Detalles en Gs. tiene que fijarse con el código viejo | B | Hecho: salida capturada antes de tocar `main` |

## Hallado en la prueba por pantalla (09/12)

«Finalizar con Factura» (F12 del pago) guarda e imprime la factura **antes** de que exista la venta y la vincula
después (`vincularFacturaLegalAVenta`): al imprimir no hay cobro y el bloque Detalles no sale (igual en el ticket
en Gs.). F11 / F8 / delivery sí lo muestran. Decisión de Franco: el desktop imprime al vincular —PR aparte en el
desktop (`plan-301-factura-ligada-imprime-al-vincular.md`)—. Este PR va primero.

Para eso el filial agrega al schema `reimprimirFacturaLegal(id, sucId, printerName): Boolean`
(`factura-legal.graphqls`). El método Java ya existía y ataja sus errores devolviendo `false`, pero no estaba
expuesto (`FieldUndefined`). Al exponerlo exige el acceso a la caja de la factura (o de su venta), como
`ticketEscpos` y `reimprimirVenta`; el rechazo va fuera del `try` para que llegue como error. El desktop lo usa solo cuando no hay venta vinculada (venta sin respuesta,
rechazada o vínculo fallido); la venta vinculada se imprime por `reimprimirVenta`, que ya está en producción.
Probado por pantalla: facturas 0037426 a 0037433 de la base local, un solo papel con Detalles en cada caso.

Las reimpresiones de la lista de facturas van al central (#758 del central), no a este código.

## Datos nuevos

Ninguno.

## Qué queda sin verificar

- Impresoras distintas de la PRT80 (mismo ESC/POS de texto; sin comandos nuevos).
- Facturas de 10.000.000 Gs. o más: la columna Final de Gs. pasa de 32 (igual que hoy en el ticket en Gs.).
- La copia del ticket en el central (ver auditoría).
- Monedas fuera de Gs./R$/US$: la línea de la moneda de la factura sale con su ISO; no se agrega fila
  para ARS.
