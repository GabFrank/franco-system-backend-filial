# Plan #307 — SIFEN rechaza con 1862 las facturas con descuento global

Issue: filial #307. Rama filial: `fix/sifen-descuento-global-porcentaje` (desde `develop`).
Rama de la librería: `fix/descuento-global-por-cantidad` en `GabFrank/rshk-jsifenlib` (desde `master`).

## Diagnóstico (13/12, bodega, datos reales)

1862 = «El descuento global sobre el precio unitario por ítem no coincidente con lo informado».
En los últimos 20 días hubo 1251 facturas rechazadas con ese código.

SIFEN recalcula el descuento de cada ítem como `dPUniProSer × dPorcDescTotal / 100` y lo compara con
`dDescGloItem`. De 703 facturas aprobadas con descuento global y cantidad 1, ninguna difiere en 1 Gs
o más; las 250 rechazadas con cantidad 1 difieren todas en 0,9 Gs o más.

Las causas son dos:

1. **La librería (1001 de 1251).** `TgTotSub` suma `dDescGloItem` (unitario) sin multiplicar por
   `dCantProSer`, a diferencia de `dDescItem` en la línea de arriba. Con cantidad mayor a 1, el
   `dTotDescGlotem`, el `dDescTotal` y el `dPorcDescTotal` salen mal. Ninguna aprobada con
   descuento global tiene cantidad mayor a 1.
2. **El filial (el resto).** `prorratearDescuentoGlobal` reparte el descuento en guaraníes enteros
   por línea y el último ítem absorbe el residuo. Así el unitario de cada ítem se aleja de
   `precio × porcentaje` más de lo que SIFEN tolera.

Lo que ya estaba (PR #135 y `b932d8bf`, 22/09): el unitario en vez del de línea y el cierre de la
suma. Sigue valiendo, pero no cubre ninguna de las dos causas.

## Decisión (Franco, 13/12): opción 1

El porcentaje va con 2 decimales. El filial calcula `p = descuento × 100 / totalBruto` **redondeado
hacia arriba** a 2 decimales y a cada ítem le da `dDescGloItem = dPUniProSer × p / 100` (4 decimales).
`totalBruto` es `Σ dPUniProSer × dCantProSer` con el precio y la cantidad **tal como van al DE** (ya
convertidos y redondeados), no `Σ item.getTotal()`. Lo que se declara a SIFEN es el descuento que ese
`p` permite, nunca menor que el del ticket. Lo supera como mucho en el 0,01 % del total bruto: 100 Gs
en una factura de 1.000.000 Gs.

Hacia arriba porque así el total del DE nunca queda por encima de lo cobrado (`dMonTiPag`). Datos
(bodega, 10 días): 74 facturas aprobadas tienen pago mayor que `dTotGralOpe` (el redondeo a 50 Gs) y
ninguna tiene pago menor, así que un pago menor al total no tiene precedente. Se descartó cerrar la diferencia con `dDescItem`
porque no se sabe cómo lo valida SIFEN.

Con la librería corregida, `TgTotSub` recalcula `dPorcDescTotal = round2(100 × D / (dTotOpe + D))`
con `D = Σ dDescGloItem × cantidad`. Como `dTotOpe` suma los `dTotOpeItem` redondeados a guaraníes
(`TgTotSub.java:64`), el denominador no es exactamente `Σ precio × cantidad` y `p` podría correrse
(auditoría eje B). Simulado sobre las 1251 facturas rechazadas de 20 días, con el cálculo nuevo y el
redondeo de la librería: el porcentaje recalculado es igual a `p` en todas, y la diferencia por ítem
contra `precio × p / 100` es 0.

En moneda extranjera `p` es el mismo, porque es una proporción, y se aplica al precio ya convertido:
desaparece la conversión del descuento por tipo de cambio.

Hacia arriba, un descuento positivo nunca da `p` = 0: el mínimo es 0,01 %. Sin descuento no se manda `dDescGloItem`.

## Auditoría del plan (paso 5)

- **Eje A:** el pago (`dMonTiPag`, `SifenService.java:1951`) queda con el total del ticket y el DE
  con otro. Resuelto: `p` hacia arriba, para que el pago nunca sea menor al total. También pidió
  mantener la guarda por la API REST; queda como `p > 100`. Central: no cambia (`TgValorRestaItem`
  vacío en `SifenNotaCreditoBuilder.java:197`). Nada imprime ni guarda `dDescGloItem`.
- **Eje B:** el `p` recalculado podría correrse por el redondeo de `dTotOpeItem`. Simulado con datos
  reales: no se corre. Además, `totalBruto` debe salir de lo que va al DE y la tolerancia del test era
  laxa. Los dos quedan corregidos arriba. Rollback: solo JAR y librería, sin migraciones; un filial
  frc.15 con la librería nueva no empeora.

## Fases

### Fase 1 — librería `rshk-jsifenlib` 0.2.4-frc.16

- `TgTotSub.setupSOAPElements`: `dTotDescGlotem` suma `dDescGloItem × dCantProSer`, igual que
  `dTotDesc`.
- `build.gradle` y `README.md`: versión `0.2.4-frc.16`, como en `296aefc` (frc.15).
- Test JUnit 4 nuevo (`TgTotSubDescuentoGlobalTest`): arma un `gCamItem` con cantidad 8, precio
  5000 y `dDescGloItem` 45,875, llama a `setupSOAPElements` sobre un `SOAPElement` y verifica
  `dTotDescGlotem` = 367 y `dPorcDescTotal` correcto. También un caso con cantidad 1 que no cambia.
- Gate: `./gradlew clean build` (es lo que corre `publish.yml`).
- Publicación: el paquete lo publica `publish.yml` cuando se **publica una release** en GitHub. La
  release `v0.2.4-frc.16` la crea quien mergea el PR (Gabriel o Franco), no Claude.

### Fase 2 — filial

- `pom.xml`: `jsifenlib` `0.2.4-frc.15` → `0.2.4-frc.16`.
- `SifenService`: `prorratearDescuentoGlobal` se reemplaza por el cálculo de `p` y, dentro del loop
  de ítems, `dDescGloItem = precioUnitario × p / 100` con escala 4. Se borra la conversión por tipo
  de cambio. La guarda se mantiene como `p > 100` con `IllegalArgumentException`: la API REST
  (`FacturaLegalApiService.java:235`) acepta un descuento mayor al bruto y daría `dTotOpeItem`
  negativo (0160). Como corre en el ensayo de `validarGeneracionDE`, corta antes de guardar.
- `SifenDescuentoGlobalTest`: se reescribe para el nuevo cálculo. Casos: sin descuento, total bruto
  cero, lista vacía, la factura de BUDWEISER (cantidad 8 + cantidad 1, descuento 161 sobre 54.000),
  cantidad 1 con varios ítems, moneda extranjera, pesable (cantidad 0,750) e ítems caros.
  Cada caso arma el XML con la librería frc.16 (`TgTotSub.setupSOAPElements`) y verifica que
  `dPorcDescTotal` sea exactamente `p`, que `|dDescGloItem − dPUniProSer × dPorcDescTotal / 100|`
  sea menor a 0,0001 en todos los ítems y que el descuento declarado no sea menor al del ticket. Se
  suma un caso chico (total de 1.000 Gs, varios ítems y un pesable de 0,750) y uno de descuento mayor
  al bruto que tira la excepción. El caso BUDWEISER falla con frc.15.
- Gate: `./mvnw clean verify -B -DskipFlyway=true`.

## Migraciones y datos nuevos

N/A: no hay columnas, tablas, claves ni enums nuevos. La tabla de datos nuevos queda vacía.

## Piezas fuera del cambio

- **Central: N/A** porque no setea `dDescGloItem` ni `dDescItem` en ningún documento
  (`git grep setdDescGloItem origin/develop` sin resultados), y ya usa frc.15.
- **Desktop, mobile y PWA: N/A**, no arman XML.

## Orden y despliegue

1. PR de la librería → merge → release `v0.2.4-frc.16` → el paquete existe en GitHub Packages.
2. Recién ahí el PR del filial pasa el CI (sin el paquete, Maven no resuelve la dependencia). El CI
   lo baja con `PACKAGES_PAT` (`ci.yml:42-57`), el mismo que resolvió frc.15 en `f9c8ffde`.
3. El filial se propaga solo por `check-update.sh` en los tres canales. Ningún dato replicado
   cambia, así que no hay orden contra el central.

## Pruebas de runtime

- Filial propio en el 8082 (sucursal 24) con la librería frc.16 en `~/.m2` (`publishToMavenLocal`).
- Prueba real contra SIFEN PROD, como en la prueba del 12/12: reservar un número de la 24 en prod,
  emitir en local una factura con descuento global y un ítem con cantidad mayor a 1 (más un ítem
  caro, para que haya diferencia por redondeo de `p`), enviarla con `SifenPrueba` y cancelarla
  después. Esto escribe en prod (número reservado y la factura cancelada copiada a la 24): **se pide
  el sí antes de cada escritura**.
- Se prueba también una factura en USD con descuento global si el alpha o el local tienen precios en
  USD (ver memoria `probar-pdv-en-otra-moneda-local`).

## Qué queda sin verificar

- La regla exacta de SIFEN: está inferida de datos (tolerancia menor a 1 Gs), no del Manual
  Técnico. La prueba real la confirma para los casos probados.
- Las facturas ya rechazadas (1251 en 20 días) no se reenvían solas. Reemitirlas es otro trabajo:
  se anota en la issue.
- El total del DE puede quedar por debajo del ticket en hasta 0,01 % del bruto (simulado: hasta
  52,6 Gs en las 1251 rechazadas). El DE y el libro de IVA declaran ese descuento de más.
- Que SIFEN acepte un pago mayor al total sin redondeo a 50 de por medio: las 74 aprobadas son todas
  de redondeo. La prueba real lo cubre con una factura donde `p` redondea.

## Prueba real (13/12, SIFEN PROD)

Factura 021-001-0038165 de la 24 (timbrado detalle 108, número reservado en producción), emitida
desde el filial local con esta rama y jsifenlib frc.16: 8 × 5.000, 1 × 123.457 y 1 × 3.000, con
1.500 de descuento global. `dPorcDescTotal` 0,91 y cada `dDescGloItem` igual a `precio × 0,91 / 100`
(45,5 / 1123,4587 / 27,3). Descuento declarado 1.514,76 (14,76 Gs más que el ticket), `dTotGralOpe`
164.900 y `dMonTiPag` 164.957. Lote 1078608212850243546: **Aprobado 0260**. Cancelada en SIFEN
(evento 90213042, 0600) y copiada cancelada a la 24 de producción (factura 53859, DE 53694); llegó
al central por réplica.
