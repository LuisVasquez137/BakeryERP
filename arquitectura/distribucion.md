# Precios, despacho, reparto e inventario de tienda

> Detalle movido desde CLAUDE.md. Leer antes de tocar este módulo.

### Listas de Precios — cascada
`PriceList` con `type` (RETAIL|WHOLESALE|CUSTOM) y `isDefault` por tipo. `Branch.defaultPriceListId` opcional; si no, default del tipo WHOLESALE.

**Cascada `resolveWholesalePrice`**:
1. `ProductPrice(productId, listId)` con `unitPrice>0` → override.
2. `priceFactor` (0..1+, ej. 0.80) × `product.salePrice` → calculado.
3. Nada → `unitPrice=0`, `source=NONE`. **Bloquea cierre del despacho.**

`ResolvedPrice.source` (PRODUCT_OVERRIDE|LIST_FACTOR|NONE) se serializa como `DispatchNoteLine.priceSource` (snapshot inmutable — auditoría).

**Seed**: primer ingreso a `PriceListAdminScreen` crea "Cliente final" (RETAIL default) y "Sucursales" (WHOLESALE default) vía `ensureSeedLists(companyId)`.

**Sync salePrice ↔ lista RETAIL default**: en tab "Precios" del form de producto, fila de RETAIL default es readonly y refleja el `salePrice` de tab General. `salePrice` es única fuente de verdad para retail; se persiste también como `ProductPrice` en RETAIL default.

**Override vacío**: pasa el listId a `priceListIdsToReset` y el VM borra el doc `ProductPrice` — vuelve a aplicar factor o "sin precio".

Permisos: `MANAGE_PRICE_LISTS`, `VIEW_DISPATCH_VALUE` para ver montos.

### Despacho (`DispatchNote`) — flujo post-producción

Al `completeLot` se crean **`DispatchNote` DRAFT por cada `sourceOrderId`** (`createDispatchNotesForLot`, idempotente).

**Ciclo:**
```
DRAFT → READY (empaque cerró) → IN_TRANSIT (salió a reparto)
       → ARRIVED (acuse de llegada) → DELIVERED / DELIVERED_WITH_DISCREPANCY
       o CANCELLED (solo DRAFT/READY)
```

**Recepción en 2 pasos** (refleja flujo real):
1. **`acknowledgeArrival`**: IN_TRANSIT→ARRIVED. La encargada verifica TIPOS de pan; libera al repartidor. Sin stock todavía.
2. **`confirmReception`**: ARRIVED→DELIVERED. La encargada cuenta con calma, ajusta cantidades y razones (FALTANTE/DAÑADO/SOBRANTE). Dispara `applyMovement` RECEPCION a `FinishedStockRepository`.

Acepta `confirmReception` también desde IN_TRANSIT (flujo rápido).

**El ingreso de la recepción no se puede perder ni duplicar (18 nov 2026).** Caso real: Calvario →
Bombero el 17 nov quedó DELIVERED con 0 de 30 ingresos (y 3 notas viejas a medias): el encabezado
se guardaba y después cada producto iba con `applyMovement` (transacción, id al azar); si la app
se cerraba o fallaba en medio, la guarda de estado impedía reintentar y el error se iba en un
snackbar. La sucursal vendía en negativo hasta que el conteo de la noche lo tapaba como AJUSTE.
- El encabezado sale con **`stockPending = true`**; `applyReceptionStock` lo apaga con escritura
  parcial cuando el último ingreso quedó.
- Un ingreso **por producto** con id fijo `recepcion_{nota}_{producto}` vía `applyMovementOnce`:
  reintentar desde cualquier lado no duplica. Ingresos viejos (id al azar) se restan y solo entra
  lo que falta.
- **Verificación antes del acuse**: al final `applyReceptionStock` vuelve a leer los RECEPCION de la
  nota y compara por producto contra lo contado; si falta algo lanza error y `stockPending` sigue
  prendido. El `LoadingOverlay` se queda hasta ese punto: "Conteo registrado" solo sale verificado.
- `confirmReception` sobre una nota ya DELIVERED* no toca el conteo: solo completa ingresos. El VM
  reintenta una vez en silencio; si sigue fallando, `receptionFailure` abre un diálogo fijo
  "No se cargó todo el inventario" con **Reintentar** (`retryReception`, reusa las líneas contadas)
  y "Después". El mensaje distingue si el conteo alcanzó a guardarse (no volver a contar) o no.
- Si la app se cerró a medias, al reabrir la nota `ClosedNoteSection` muestra "Falta cargar el
  inventario" con Reintentar en vez del acuse verde. Decisión del dueño: la empleada no tiene que
  ir a otra pantalla.
- **Ingresos en paralelo** (`async` por producto): cada producto es su propio doc de stock, así
  que las transacciones no se pisan. Una nota de 30 productos bajó de ~10 s a ~2-3 s de overlay.
- **Franja global** `PendingReceptionsStrip` bajo el encabezado de toda la app: `BrandTopAppBar`
  dibuja `LocalAppTopStrip` (lo provee `AppNavigation`), así sale en las 136 pantallas sin
  tocarlas. Escucha `observePendingReceptions` (query `stockPending == true`, ~1 lectura al abrir
  si está vacía), filtra por `canAccessBranch` del destino y oculta las de menos de 60 s
  (la caja que recibe aún las está cargando; si no, parpadearía en todas las tablets) salvo las
  que fallaron en esta misma tablet. Un tic de 15 s re-evalúa el plazo sin leer Firestore.
  Reintentar completa todas las que ve.
- **Por qué no la franja durante la carga normal** (decisión 18 nov): dejar a la encargada irse a
  la caja mientras sube el pan era vender en negativo justo lo que no entró, y cambiar de app a
  media carga es lo que corta el proceso. El overlay corto bloquea; la franja es solo para fallas.
- Respaldo silencioso: `completePendingReceptions` corre al abrir el tablero de Reparto, solo
  sobre notas con más de 2 min (`PENDING_GRACE_MS`).
- Datos: `functions/tools/fix-missing-dispatch-receptions-2026-11-18.js` escribe la RECEPCION con
  el id fijo + AJUSTE igual en negativo (el conteo ya lo había cubierto; saldo intacto).

**Cerrar el conteo se acusa con diálogo, y ése es el que navega.** Al cerrarlo la nota pasa
a DELIVERED y `DispatchNoteReceiveScreen` vuelve a dibujar **el mismo formulario de conteo**
(su rama `else` cubre todo lo que no es IN_TRANSIT), así que quien contó no tenía señal de
que el ingreso hubiera quedado registrado — el único aviso era `lastReceptionSummary`, que
ninguna pantalla consumía. Ahora `DispatchUiState.receptionResult` lleva unidades, productos
y discrepancias hasta un `AlertDialog` sin descarte por fuera, y su botón es el que hace
`onNavigateBack()`. El acuse de llegada (paso 1) sigue saliendo solo con `isSaved`: ahí no
hay nada que reportar más allá de "el repartidor se puede ir", y por eso la condición es
`isSaved && receptionResult == null`.

**Pre-llenado**:
- Empaque: `packedQuantity = requestedQuantity`. Si difiere → `packedReason` obligatorio.
- Recepción: `receivedQuantity = packedQuantity`. Si difiere → `discrepancyType` + `receivedReason`.

**Bloqueos**:
- DRAFT→READY bloqueado si alguna línea tiene `priceSource=NONE`. Los pedidos especiales llevan `SPECIAL_ORDER` y quedan exentos (ver "Pedidos especiales").
- `cancelNote` bloqueado en IN_TRANSIT o terminales; `restoreNote` solo desde CANCELLED.
- Discrepancia NO devuelve stock a planta (queda como pérdida en tránsito en Kardex).

**Cancelar una nota no la borra, y se puede deshacer.**

Cancelar era un botón a un toque sin confirmación, y la nota cancelada no aparecía en
ninguna de las cinco pestañas: se leía como borrada, sin forma de ver qué se canceló ni de
volver atrás. Y el pan cancelado —que ya estaba horneado— desaparecía del sistema entero.

- **`cancelNote`** guarda `statusBeforeCancel`, `cancelledAt/By`, `cancelReason` (opcional) y
  `plantAbsorbedAtCancel`, y **suma `packedQuantity` al `FinishedProductStock` de la planta**
  como `AJUSTE`: ese pan existe y se queda físicamente ahí. No hay doble conteo con
  `absorbLeftoverIntoPlant` — aquél ingresa lo **no** empacado (`requested − packed`) y éste lo
  empacado. Tampoco con el cierre de empaque: `observePackingViewForBranchDateShift` y
  `closePackingForBranchDateShift` filtran `status == DRAFT`, así que la cancelada ya salió.
- **`restoreNote`** devuelve la nota a `statusBeforeCancel` (READY → "Listas", DRAFT → la matriz
  de empaque) y **descuenta de la planta** lo que la cancelación le sumó. Notas canceladas antes
  de esto no traen el campo: vuelven a DRAFT y no mueven inventario, porque tampoco lo movieron
  al cancelarse — para eso existe `plantAbsorbedAtCancel` como hecho guardado y no como algo
  deducido del estado.
- **Un solo helper para los dos sentidos** (`applyPlantAbsorption`, con `sign` ±1): un reverso
  escrito aparte termina usando otra cantidad y deja pan fantasma en la planta. Agrupa por
  `productId` porque una nota puede repetirlo (especiales consolidados) y `applyMovement`
  lee-modifica-escribe el stock — dos llamadas seguidas sobre el mismo doc se pisan.
- **El encabezado se escribe ANTES de mover stock**, igual que `receivePurchase`: si el
  movimiento falla a media aplicación, un reintento choca con la guarda de estado en vez de
  sumar el pan dos veces.
- **La pestaña "Canceladas" solo aparece cuando el día tiene alguna** — mismo criterio que
  Facturas/Compras rápidas en Compras. Con ella el `TabRow` fijo pasa a `ScrollableTabRow`: seis
  pestañas repartidas a lo fijo dejan "Pendiente conteo" ilegible en teléfono.
- El botón de restaurar vive en el **detalle** y no en la lista: mueve inventario, y quien lo
  toca tiene que estar viendo qué pan y cuánto. Los dos diálogos dicen el número de unidades y
  a qué sucursal le pega antes de confirmar.

**Self-dispatch** (`markAsLocalDispatch`): si `originBranchId==destinationBranchId` y READY, botón único **"Marcar como recibida en mostrador"** salta a DELIVERED sin reparto. Suma a `FinishedProductStock` de la planta.

**Permiso `VIEW_DISPATCH_VALUE`**: oculta `unitWholesalePrice` y `totalValueWholesale` en todas las pantallas (solo OWNER por defecto).

**Scroll en las pantallas de lista larga**: la lista de productos va en un `LazyColumn` con `Modifier.weight(1f)` dentro de la Column de la pantalla, con encabezado y botón de acción fijos arriba y abajo. Puesta en una Column plana, una nota con muchos productos empuja las últimas filas y el botón fuera de pantalla sin scroll que las alcance — le pasó al checklist de llegada de `DispatchNoteReceiveScreen`, que dejaba a la encargada sin poder firmar el acuse.

**Con letra grande del sistema, lo "fijo" también se come la pantalla** (Pacajá, oct 2026): al agregar la tarjeta de canastas, encabezado + instrucciones + canastas + botón ya no cabían en un teléfono con la letra agrandada; el `LazyColumn` quedó con altura 0 (0/29, sin casillas que marcar) y el dueño firmaba la llegada por la encargada durante una semana. Ahora en el paso 1 todo va dentro del `LazyColumn` y **solo el botón queda fijo**. Regla: en pantallas de lista + acción, lo único fijo es el botón; tarjetas informativas van como `item` de la lista. Filas de chip + campo usan `FlowRow` para que bajen de línea en vez de aplastarse.

**Pantallas**: `DispatchNoteListScreen` (tabs por status, filtro mes, listener vivo), `DispatchNotePackScreen` (input por producto, razón si difiere, bloquea si precio NONE), `DispatchNoteReceiveScreen` (UI alterna por status), `DispatchNoteDetailScreen` (read-only con timeline).

**Agrupado por masa en empaque/recepción/detalle**: `DispatchNoteLine` no trae `recipeId` (viene de `ProductionOrderLine`, que tampoco lo tiene), así que en vez de snapshotearlo se resuelve en cliente reutilizando `ProductionUiState.recipeRefByProductId` (`ProductionViewModel.loadRecipeRefByProductIdIfNeeded`, ya cacheado) + `groupByMasa` de `presentation/production/MasaGrouping.kt` — ambos son `internal`, visibles igual desde `presentation/dispatch` porque `internal` en Kotlin es de módulo, no de paquete. `DispatchNotePackScreen`, las dos secciones de `DispatchNoteReceiveScreen` (`ArrivalChecklistSection`, `CountSection`), `DispatchNoteDetailScreen` (`LinesSection`) **y `PackingMatrixScreen.kt`** (`PackingMatrixTable` para tablet, `PackingBranchTabs` para móvil — la pestaña "Por empacar", que es la que se abre por defecto al entrar a Despacho, así que es la que más importa) reciben `productionViewModel` como parámetro nuevo solo para esto — mismo patrón que ya usaba `ProductWeightsScreen`. **Ojo**: "Despacho" tiene 4 pantallas con lista de productos, no 3 — la matriz `PackingMatrixContent` (pestaña "Por empacar" por defecto) es la que más se usa y es fácil pasarla por alto porque vive en un archivo separado (`PackingMatrixScreen.kt`) y no en `DispatchNote*Screen.kt`.

### Sacar a tienda y el cuadre del resto (29 oct 2026)

Cómo trabaja la planta de verdad: primero se cuenta lo de las sucursales (el piloto espera);
si hay clientes en el mostrador de la planta se saca pan a la venta y se anotaba en un
papelito, y el POS vendía en negativo hasta cerrar la nota de la planta; el resto se cuenta
cuando ya salió el piloto. Y cuando salía de más no había dónde ponerlo: el pan de más ya
había entrado solo al inventario al completar el lote, sin que nadie lo tuviera en la mano.
Modelo puro en `model/PlantCounterPull.kt` (`PlantCounterPullTest`).

- **"Sacar pan a la tienda"** (botón naranja abajo del empaque, solo si la planta tiene nota
  propia en el turno): diálogo con buscador, un campo por pan, "+10" y un solo botón "Pasar N a
  la tienda". `DispatchRepository.pullToPlantCounter` suma en el servidor
  `DispatchNoteLine.counterPulledQuantity` (la línea antes que el stock) y mete `RECEPCION` a la
  planta en ese momento. "Corregir" escribe la diferencia (movimiento negativo), nunca bajo 0.
- **El pan de la planta se cuenta, no se marca**: en su pestaña, tocar el círculo o la cantidad
  abre `PlantRemainderCountDialog`: contó el panadero − se fue a sucursales − ya en tienda =
  deberían quedar. Se teclea lo que hay en el estante (el campo arranca vacío a propósito: si
  viniera prellenado se aceptaría sin contar). `packedQuantity` = en tienda + estante; si no
  cuadra, la razón de la línea dice "Faltan/Sobran N contra el conteo del horno" y le llega al
  dueño en el aviso de cambios al cerrar. Ya no pide donante para subir: lo de más es de la planta.
- **Al cerrar la nota de la planta solo entra lo que falta** (`stockStillToEnter` =
  empacado − sacado), en `markAsLocalDispatch` y en `applyPlantAbsorption` (cancelar/restaurar).
- **El cuadre** (`plantRemainderFor`) suma las líneas del producto en los lotes del turno
  (sin conteo del panadero = no compara), las notas ya cerradas del turno (el listener solo trae
  DRAFT; `refreshPlantCountSources` las lee al abrir el turno, al ir a contar y al cerrar) y lo
  sacado. Lotes por el `lotId` de las notas, no `getActiveLotsForBranchDate` (lee todos).
- **Un solo ingreso por pan**: `completeLot` ya no mete el pan de más ni el excedente del mínimo
  de los productos que están en la nota propia de la planta (`getNotesForLot`); si no puede
  leerla, ingresa como antes y avisa. `absorbLeftoverIntoPlant` salta esos productos (el
  sobrante de las sucursales sigue en el estante y entra con el conteo), salta la nota propia
  (su empacado es la verdad: si salió de menos ya no entra lo pedido) y solo mira las notas que
  ese cierre sí cerró (antes también las que seguían en empaque, y se repetían al siguiente).
- **Transición**: todos los aparatos (tablet del panadero y los de empaque) con la misma
  versión, instalada con el empaque del día cerrado; un lote completado con la app vieja ya metió
  su pan de más.
- `adjustNoteLineForOrder` no borra una línea de la planta con pan ya sacado: la deja en 0 pedido.
- **Reporte del cuadre** (sección "Cuadre del pan en la planta" del Reporte de producción,
  `model/PlantCountReport.kt`, `PlantCountReportTest`): faltaron/sobraron, por pan y por turno
  con quién contó y quién cerró (`packedByUserName`). Sale de la **foto que guarda cada línea al
  contarse** (`recordPlantRemainderCount`: `plantBakerCount`, `plantSentToBranches`,
  `plantCountedByName`), no de releer los lotes: es con lo que se aceptó la diferencia, y un lote
  corregido después no la cambia. Las líneas sin foto (notas anteriores al cuadre) no entran: con
  el pan de más ya ingresado solo, darían faltantes que nadie aceptó.

- **Mandar de más con lo que quedó en la planta (26 nov 2026)**: antes subir la cantidad de una
  sucursal obligaba a escoger otra sucursal donante, y el pan de la planta (estante sin contar,
  `packedQuantity` 0) nunca aparecía: no se podía subir, y lo del redondeo a bandejas se repartía
  después con traslados. Ahora el diálogo "Ajustar cantidad" ofrece primero, ya elegido, "Lo que
  quedó en la planta" (`plantRackSpareFor`, `PlantRackSpareTest`): sin conteo del panadero = pedido
  de la tienda de la planta − sacado − lo ya dado de más a otras; con conteo = horneado − lo de las
  demás − lo de ésta − sacado. No escribe nada en la nota de la planta: el cuadre lo resta al
  contar (`sentToBranches`). Razón de la línea: "Se tomó de la planta". Con el estante ya contado,
  la nota de la planta es un donante normal. Si la planta no tiene ese pan en su nota propia, sigue
  pidiendo otra sucursal (ese pan de más ya entró al inventario al completar el lote).

### Reparto — el tablero del día (oct 2026)

**Despacho es solo de la planta** (`DISPATCH_PACK`): la matriz de empaque de siempre y
"Cerrar turno". Sus pestañas (Listas, En tránsito, Pendiente conteo, Recibidas) se fueron:
**Reparto es el tablero de todos** (`DeliveryBoardScreen`, permisos
`MANAGE_DELIVERY_RUNS`/`DRIVE_DELIVERY`/`RECEIVE_DISPATCH`/`VIEW_PRODUCTION`). La sucursal
firma la llegada y cuenta desde ahí; las pantallas de recepción y detalle no cambiaron, solo
desde dónde se llega. Diseño aprobado con prototipo antes de construir.

- **Una tarjeta por sucursal y viaje**, agrupadas por viaje (`tripOfNote`: el pan de noche de
  Pacajá aparece en el 2º viaje, que es cuando sale). Etapas (`boardStage`): En empaque
  (barra que crece por panes) · Lista para salir · En camino (carretera mínima, camión blanco,
  pin) · Llegó-falta contar · Recibida/cancelada (plegadas al final).
- **Solo late lo que te toca** (`BoardViewer.isMyTurn`): a la planta lo listo sin camión, a la
  sucursal lo que falta contar. El dueño lo ve en **modo supervisión**: tiene todos los
  permisos y si le latiera todo lo que puede hacer, no le serviría para ver lo atrasado.
- **Excepción de paleta aprobada por el dueño:** el chip "Llegó · falta contar" lleva letra
  BLANCA sobre `Accent` (2.6:1, contra la regla de abajo). Acotada a esta pantalla, en
  `styleOf` de `DeliveryBoardScreen`; el resto de la app sigue con `OnAccent`.
- **Avance de empaque en vivo**: `DispatchNote.plannedUnits/packedUnits`, caché recalculada
  desde las líneas (`refreshPackedUnits`) en cada marca/corrección. Recalcular y no sumar:
  varias pantallas reescriben el encabezado entero y un contador se desfasaría para siempre.
- **Estimado de llegada sin GPS**: `deliveryLegStats/{origen}_{destino}` guarda lo que suele
  tardar cada tramo; se actualiza al firmar cada llegada (`recordLegSample`, pesa 25% la
  última, descarta firmas de más de 4 h). Con menos de 3 muestras no se promete un minuto
  ("Salió hace X min") pero el camión igual avanza, con 15 min por parada de supuesto.
  Nunca llega al pin solo: llega cuando la sucursal firma.
- **Ruta fija por planta** (`Branch.deliveryRouteOrder`, ícono de ruta en la barra): orden de
  las paradas al despachar. Separada de `dispatchBranchOrder` porque el camión se carga al
  revés de como entrega.
- **Hoja de reparto en un toque**: "Despachar Nº viaje" en el encabezado del viaje abre una
  hoja con todo lo listo ya marcado en orden de ruta y el repartidor/vehículo del último viaje
  igual (`DeliveryRun.trip`). "Salir" = `saveRun` + `startRun`; el "Iniciar reparto" aparte se
  olvidaba y dejaba la hoja pendiente con el camión en la calle.
- La planta toca una tarjeta en empaque → la matriz abre ya en esa sucursal, turno y día
  (`DispatchViewModel.focusPacking`).

#### La cadena de cada entrega (`model/UnitChain.kt`, `NoteChainSheet`)

El dueño (y quien maneja la planta que la mandó) toca una entrega en el tablero y ve, por
producto, **pedido → empacado → contado**, con el eslabón donde empezó a faltar
(`ChainLine.firstBreak`: producción, empaque, o camino/recepción) y quién estaba en cada paso
(empacó, llevó, firmó la llegada, contó). La encargada de sucursal no la ve: saber quién perdió
su pan genera roces que no ayudan a encontrarlo.

- **Motivos de lista fija** (`PackingReason`, `ReceptionReason`, selector `ReasonPicker` con
  "Otro" + detalle obligatorio). En dos semanas de datos reales el empaque decía "no se iso",
  "nose iso", "f" y "no salio" para lo mismo: con texto libre no se podía sumar nada. Se
  guardan como texto legible para que las notas viejas se lean igual.
- **El traspaso entre sucursales dice a quién**: "Se tomó de Calvario" / "Se pasó a Democracia"
  (antes "reasignadas a otra sucursal"). No cuenta como pérdida (`isTransfer`).
- Un empaque corto se atribuye a **producción** si dice "No alcanzó la producción" o si el turno
  horneó menos de lo planeado de ese pan (con conteo confirmado); si no, a empaque.
- El horno no sabe para quién es cada pan: el dato del turno es contexto, no se reparte.
- **Canastas** (`DispatchNote.basketsSent/basketsReceived`): al cerrar el turno de empaque
  se anota cuántas van a cada sucursal (obligatorio, solo lo que viaja); al firmar la llegada
  la sucursal ve "Salieron 6" y contesta "Llegaron las 6" o cuántas — sin prellenar, para que
  no se firme sin contar. Cada canasta va a una sola sucursal aunque lleve varios panes, así
  que `basketCheck` separa el tramo camino/recepción en **Camión** (faltó canasta) o
  **Dentro de la canasta** (empaque o conteo). Notas anteriores: sin dato, no se afirma nada.
- "Dónde se pierde el pan": hecho como Auditoría del pan (26 nov 2026, abajo); falta la vista por período.

### Reparto (`DeliveryRun`)
Agrupa N `DispatchNote` para repartidor + vehículo + día.

**Status**: PENDING→IN_PROGRESS→COMPLETED/CANCELLED.

- **`saveRun`**: calcula diff `previousNoteIds` vs `newNoteIds`; añadidas → `dispatchRepository.markInTransit(noteId, runId)`; quitadas → `unassignFromRun`. Centraliza la transición.
- **Auto-cierre** (`tryAutoCompleteRun`): cuando todas las paradas están en "driver done" (ARRIVED|DELIVERED|DELIVERED_WITH_DISCREPANCY|CANCELLED), pasa a COMPLETED. Disparado desde `confirmReception` Y `acknowledgeArrival`.
- **Cancel bloqueado** si alguna parada está ARRIVED en adelante.
- **Vehículo = `FixedAsset`** con categoría que contenga "Vehículo"/"Vehiculo"/"Transporte", `active=true`, `status=ACTIVE`. Si solo hay uno, auto-preselección. Guarda `vehicleAssetId` + `vehicleInfo` denormalizado.
- Repartidor (`DRIVE_DELIVERY`) ve solo sus runs; supervisor (`MANAGE_DELIVERY_RUNS`) ve todas las de sus sucursales accesibles.

### Inventario de Tienda (`FinishedProductStock` + `FinishedStockMovement`)

Plano `companies/{c}/finishedStocks/{branchId}_{productId}` con `currentStock` + `avgUnitCost` (promedio ponderado).

**Recalculo `avgUnitCost` en `applyMovement`**:
- Ingreso (qty>0): `avg = (stockPrev × avgPrev + qty × unitPrice) / (stockPrev + qty)`.
- Salida (qty<0): stock baja, avg se mantiene.

**Tipos**: RECEPCION (auto), VENTA, MERMA, AJUSTE, TRANSFERENCIA (traslado entre sucursales, ± con costo), DEVOLUCION, PORCIONADO.

### Kardex en tabla y conteo que no se repite (3 nov 2026)

Las encargadas veían productos en negativo y el sistema decía Q1,700 de merma en noviembre.
Diagnóstico con datos (`functions/tools/inspect-stock-integrity.js`, `inspect-merma-sources.js`):

- **Kardex en tabla** (`FinishedStockMovementListScreen`): Había · Cambio · Quedó, fila en rojo
  cuando queda negativo. El movimiento **no guarda saldo** (el cobro del POS suma en el servidor
  sin internet y no lo conoce), así que se reconstruye sumando todo el historial
  (`model/KardexBalance.kt::buildKardexTable`, `KardexBalanceTest`); si la suma no cuadra con
  `currentStock` la pantalla lo dice. `getMovementsForProduct` ahora filtra en el servidor por
  sucursal + producto (antes leía el Kardex de toda la empresa).
- **Cierre del conteo repetible** (Bombero 29 oct se aplicó dos veces por doble toque; Almolonga
  29 oct se cayó a medias, quedó DRAFT y se reaplicó al día siguiente): los movimientos del
  conteo llevan id fijo `bc_{conteo}_{producto}_{tipo}` y entran con
  `FinishedStockRepository.applyMovementOnce` (lee el movimiento en la misma transacción; si
  existe, no hace nada). La ventana de ventas de grupo se escribe en el encabezado **antes** del
  primer movimiento y queda congelada, así un reintento reparte lo mismo; el conteo siguiente
  arranca en `salesWindowUntil` del anterior (no en `closedAt`, que con un reintento tardío se
  comería ventas). Guarda de doble toque en `BreadCountViewModel.closeCount`.
- **Los negativos entran al conteo** (`currentStock != 0`, contado prellenado en 0): antes solo
  los positivos, y un negativo nunca se corregía. Subir de negativo a 0 no cuenta como sobrante.
- **No se "devuelven" duplicados viejos al stock**: cada conteo cerrado deja la existencia igual
  a lo contado, así que el conteo siguiente ya los absorbió (salieron como sobrante). Devolverlos
  dejaría el inventario mal. `tools/repair-counts-nov2026.js` solo anota los movimientos, anula
  los borradores colgados (`BreadCount.voidReason`, van CLOSED para que ninguna versión de la app
  los cierre, líneas con merma 0) y une el "Chile En Escabeche" repetido.
- **Conteo de la noche a ciegas y por muestra** (`BreadCount.blind`): contar ~150 productos
  diario no se sostiene, y lo vendido suelto ya se descuenta al cobrar. `openOrResume` arma la
  lista con `selectNightCountProducts` (`model/NightCountSelection.kt`, tests): todo el pan de
  grupo (sin conteo no hay reparto de la venta), los negativos, los de precio ≥ Q25, hasta 5 de
  los que más descuadraron en el último conteo y 10 al azar (semilla = hora de apertura). Lo
  que no está en la lista no se toca. Dos pasos: **contar** (no se ve esperado ni diferencias,
  renglón vacío = `counted=false`, "No hay ninguno" = 0 explícito; no se puede seguir con
  vacíos) → `lockCounts` ("Terminé de contar", `countsLockedAt`) → **revisar** (los números ya no
  cambian, también en `updateLine`; recién se ve qué no cuadró y se pone la razón) → cerrar.
  Conteos viejos (`blind=false`) siguen con el formulario prellenado. **Ojo transición**: un
  conteo a ciegas cerrado desde una app vieja toma los vacíos como 0 → merma enorme; instalar en
  todos los aparatos de la sucursal a la vez.
- Pendiente conocido: `expectedStock` es la foto al ABRIR el conteo; ventas sueltas o
  recepciones mientras está abierto se vuelven merma/sobrante falso (medido: Q48 en una semana).

### Faltantes del conteo vigilados (7 nov 2026)

El dueño no tenía cómo ver qué faltó cada noche ni quién contó (solo el total por razón en el
Financiero), y si la encargada cree que nadie lo lee pone cualquier razón.

- **Nota del faltante**: guardaba en Firestore a cada letra y el listener devolvía textos viejos
  mientras se tecleaba (letras "que se escriben solas"). Ahora vive en la fila
  (`rememberSaveable(line.id)`), se guarda 500 ms después de dejar de escribir y al salir de la
  lista; todo guardado de la fila lleva la nota visible (`emit`), para que el número o la razón
  no la pisen con la del listener. Mismo patrón para cualquier campo de texto que escriba en
  cada cambio contra un documento escuchado.
- **«Desconocido» y «Otro» exigen nota** (`BreadCountReason.needsNote`): la pantalla no deja
  cerrar y `closeCount` también lo valida (otras versiones de la app).
- **Aviso al cerrar** si `totalShortageValue` (a costo, incluye pan de grupo sin cobrar) pasa de
  `COUNT_SHORTAGE_ALERT_THRESHOLD` = Q50: `NotificationType.COUNT_SHORTAGE` con los 3 productos
  que más pesaron, razón y nota; lleva al conteo (`NotificationTarget.BREAD_COUNT`). Sale del
  `BreadCountViewModel` y no frena el cierre si falla.
- **Que se sepa**: tarjeta "El dueño revisa cada faltante" en el paso de revisión (y arriba en
  conteos viejos), y el diálogo de cierre dice si esa noche le va a llegar el aviso.
- **Reporte "Faltantes del conteo"** (Reportes → Ventas y operación, permiso sensible nuevo
  `VIEW_COUNT_SHORTAGES`, también filtra el aviso): por mes y sucursal, noches con faltante,
  totales por quien contó y por sucursal con % sin explicar, y señales (persona con ≥40% sin
  explicar y ≥Q20; mismo producto faltando ≥3 noches en la sucursal). Lógica pura en
  `domain/report/CountShortageReport.kt` (`CountShortageReportTest`); lee con
  `BreadCountRepository.getClosedCountsWithLines`. Solo merma real (`effectiveWaste`).

**La lista no sale solo de los documentos de stock** (`model/StoreInventory.kt::buildStoreInventoryRows`,
tests en `StoreInventoryTest`). Un `FinishedProductStock` nace con el primer movimiento, así que
un producto de reventa recién dado de alta no aparecía en ninguna sucursal —ni en 0— y no había
cómo saber si la factura había ingresado. Ahora cada producto de reventa activo sale en cada
sucursal (0 = "sin movimientos todavía"), con filtro Pan propio / Reventa. El producto
respaldado por insumo (huevo por docena) muestra el `BranchStock` del insumo ÷
`ingredientUnitsPerSale` y **no ofrece Ajustar**: un ajuste acá escribiría un terminado paralelo
que la venta no descuenta. `FinishedStockUiState.stocks` lleva además registros sintéticos en 0
para la reventa, porque el formulario de ajuste elige producto de esa lista (conteo inicial de
lo que ya estaba en el estante). `functions/tools/inspect-resale-stock.js` es un diagnóstico de
solo lectura de compras de reventa vs. `finishedStocks`.

Form `FinishedStockAdjustScreen` con 4 opciones (Merma, Ajuste menor/mayor, Venta directa), valida no negativo, razón obligatoria, preview "Nuevo stock: X".

**"Agregar producto" (+ en la barra, oct 2026).** El pan de planta no tiene documento hasta su
primer despacho a la sucursal, así que no salía en la lista ni en el selector y su conteo inicial
no tenía por dónde entrar (pasó en el arranque del POS de Democracia: "Pan de muerto" recién
creado). El + abre el form sin producto, que busca en `FinishedStockUiState.catalog` (todo lo
activo menos lo respaldado por insumo) y arranca en "Ajuste por más". No se muestran todos los
productos de planta en 0 en la lista: son ~150 y cada sucursal vende una parte.
**Los ingresos manuales entran al costo**: antes iban con `unitPriceAtMovement = 0`, lo que diluía
el promedio y con stock en 0 lo dejaba en 0. Ahora `registerAdjustment(unitCost)` usa el
`avgUnitCost` que ya tenía, o el `purchaseCost` de la reventa. Para cargas masivas de conteo hay
`functions/tools/load-branch-stock.js` (mismo criterio de costo) y `reset-pos-start.js` (arranque
de una sucursal: borra pruebas de caja/ventas y deja el inventario de tienda en 0).

KPIs ocultan valor de inventario sin `VIEW_DISPATCH_VALUE`. Permiso: `MANAGE_FINISHED_STOCK`.

### Porcionar pasteles (oct 2026)

El pastel que no se vendió entero se corta en la tienda y se vende por porción a otro precio.
Es una **transformación**, no venta ni merma: `−1` del entero y `+N` de la porción, tipo
`PORCIONADO`, referencia `PORTIONING` con el mismo `referenceId` en las dos puntas.

- La porción es un producto normal (precio e inventario propios) con
  `portionOfProductId/Name` + `portionsPerWhole` (se configura en el form del producto,
  "Es porción de un pastel"). Siempre se corta en tienda: se excluye del pedido a planta,
  del ajuste de pedido y del pedido del revendedor.
- **El costo pasa del entero a las porciones**: el entero sale a su `avgUnitCost` y cada
  porción entra a ese costo ÷ porciones, así el valor del inventario no cambia y el margen
  de la porción sale bien. Lógica pura en `model/Portioning.kt` (`PortioningTest`).
- `FinishedStockRepository.applyPortioning` lee el stock ACTUAL del entero, valida
  (`portioningError`: no deja cortar más enteros de los que hay; si están en el estante y no
  en el sistema, primero se ajusta el entero) y aplica en serie: primero sale el entero.
- Porciones por pastel se precargan pero se cambian al cortar (un día salen 10).
- Lo puede hacer cualquiera del mostrador (`OPERATE_POS`, `COUNT_FINISHED_STOCK` o
  `MANAGE_FINISHED_STOCK`): "Porcionar pastel" en el menú ⋮ del POS y botón de tijera en
  Inventario de tienda. Diálogo compartido `PortioningDialog` con vista previa de cómo queda
  el estante.
- No se deshace; un error se corrige con ajuste.
- **Al cobrar**: si la porción que se mete al carrito supera las porciones del inventario y
  hay enteros (`shouldOfferPortioning`), el POS abre el mismo diálogo ya con ese pastel. La
  venta no se bloquea: "Ahora no" deja la línea (con el aviso de sobreventa) y no vuelve a
  preguntar por esa porción hasta que el carrito quede vacío (`declinedPortionPrompts`).
- Pendiente: reporte de porcionado (lo que habrían dado enteros vs. porcionados).

### Transformar: pan tostado, pirujo con ajo (17 oct 2026)

Generaliza Porcionar: un producto se hace con otro que ya está en el inventario. Pan molde →
pan tostado (~1.5 empaques por molde), pirujo de mantequilla → pirujo con ajo (con mantequilla
y ajo). Se hace en Calvario. Lógica pura en `model/Transformation.kt` (`TransformationTest`).

- **Config en el producto que sale** ("Se hace de otro producto", form del producto):
  `transformFromProductId/Name`, `transformYield` (lo normal que sale de 1) y `transformExtras`
  (insumo + cantidad por unidad que sale + unidad; arreglos paralelos `transformExtra*`). Al
  guardar queda también `isMadeForStock`: se guarda hecho en la planta que lo tiene asignado, no
  sale en el pedido, las sucursales lo piden por traslado y avisa bajo el mínimo. No sale en
  "Lote para existencia" (no se hornea).
- **Se anota lo real**: el diálogo `TransformDialog` (ícono en Inventario de tienda, permiso
  `MANAGE_FINISHED_STOCK` o `MANAGE_PRODUCTION_LOTS`) pide cuántos del original se usaron y
  cuántos salieron (precargado con `floor(usados × yield)`, se corrige).
- **Movimientos** `TRANSFORMACION`, referencia `TRANSFORMATION`, mismo `referenceId` en las dos
  puntas: −original a su costo promedio, +nuevo a `(usados × costo + extras) ÷ salieron`.
  `applyTransformation` lee el stock actual del original y no deja usar más de lo que hay.
- **Extras**: se descuentan de `BranchStock` después del pan (Kardex `PRODUCCION` con el mismo
  `referenceId`); los que no llevan stock (`tracksStock = false`, la bolsa) no se descuentan.
  Al costo solo suman los de materia prima, al precio de su presentación predeterminada
  (`transformExtrasCost`): un suministro ya se fue a gasto al comprarlo.
- No se deshace; un error se corrige con ajuste.

### Traslados entre sucursales (oct 2026)

Mandar inventario de una sucursal a otra, planta incluida: pan, pasteles, porciones, reventa,
materia prima y suministros **con conteo** (`Ingredient.isTransferable`). Lo que no lleva
existencias (cloro sin conteo, conceptos de compra) no aparece. Modelo y reglas puras en
`model/StockTransfer.kt` (`StockTransferTest`); colección `stockTransfers` (historial: no se borra).

- **Dos pasos, como el despacho**. Enviar: sale del stock del origen y queda `IN_TRANSIT`.
  Recibir: el destino cuenta (cada línea arranca con lo enviado) y solo eso entra. En camino no
  está en ninguna de las dos sucursales; así el conteo de cierre del origen no se descuadra.
- **Faltante**: queda escrito en el traslado (`shortage`) y se avisa al origen; no se le cobra a
  nadie (desde la hoja no se sabe si se perdió en el camino o salió incompleto). Decisión del
  dueño, 14 oct 2026.
- **Cancelar** solo mientras va en camino, desde el origen (`SEND_STOCK_TRANSFER`): el stock y sus
  lotes vuelven con un movimiento de regreso; la salida queda en el Kardex. Recibido ya no se
  deshace: se corrige con otro traslado de regreso.
- **El costo viaja**: el producto sale al `avgUnitCost` del origen (si no hay, `purchaseCost`) y
  entra al destino a ese costo, mezclándose con su promedio (`TRANSFERENCIA` ± con
  `unitPriceAtMovement`, referencia `TRANSFER`). El insumo se valora con `costPerStockUnit()`
  (presentación predeterminada convertida a la unidad del stock, no `defaultUnitCost`).
- **Lotes**: al enviar se calcula el mismo reparto FEFO que hará `updateBranchStock`
  (`transferLotsFrom`) y se guarda en la línea; al recibir se crea en el destino un lote por cada
  uno con la misma fecha y costo (`lotsForReceived` recorta los que vencen más tarde si llegó
  menos). Así el aviso de caducidad sigue funcionando del otro lado.
- **Insumos en presentación**: "2 Saco 100 lb" o suelto en una unidad convertible
  (`packagesToBaseUnitOrNull`/`looseToBaseUnitOrNull`, los mismos del vale de planta); si no
  convierte, no deja enviar. En el Kardex del insumo el tipo es `TRASLADO`.
- **Mandar más de lo que dice el inventario** (27 nov 2026, `model/TransferStockCheck.kt`,
  `TransferStockCheckTest`). Caso: Bombero mandó 4 tostados integrales a Calvario antes de que
  salieran del horno; el saldo quedó en −4 y el conteo de la noche lo tapó con +4. Al enviar
  (traslado o pedido), `StockTransferViewModel.checkStock` relee el saldo del origen:
  - **Está en un lote abierto de la planta** (OPEN/IN_PROGRESS, de ayer a pasado mañana; lo que
    sale del lote, transformado incluido): **se retiene** con "hay 4 en el lote (Turno noche ·
    26/11). Envíalo cuando el panadero los cuente". Si no se pueden leer los lotes, pasa a
    confirmación.
  - **Cualquier otra diferencia**: "Enviar de todas formas" con el saldo a la vista. Lo de más
    queda en `StockTransferLine.sentWithoutStock` (`lineSentWithoutStock`).
  - `TransferStockDialogs` en el formulario y en el detalle del pedido.
- **El conteo nombra el negativo de un traslado**: al cerrar, una línea negativa que el conteo
  sube busca en el Kardex de 3 días una salida `TRANSFERENCIA` y la razón dice "Revisar: se envió
  en traslado VLOUXL sin existencia"; el conteo guarda `negativesFromTransfers` y avisa al dueño
  (`COUNT_SHORTAGE`, `VIEW_COUNT_SHORTAGES`). La línea negativa en el formulario dice "Revisar".
- Encabezado antes que stock en las tres operaciones; recibir y cancelar vuelven a leer y chocan
  con la guarda de estado. Líneas y lotes como arreglos paralelos en el mismo documento.
- Permisos: enviar/cancelar `SEND_STOCK_TRANSFER` (nuevo, grupo Distribución); recibir
  `RECEIVE_DISPATCH` o `MANAGE_FINISHED_STOCK` en la sucursal destino. Avisos
  `NotificationType.STOCK_TRANSFER` → `STOCK_TRANSFER_DETAIL`: al destino al enviar y al
  cancelar, al origen si llegó incompleto.
- **Reporte por sucursal** (`branchResults(transfers = …)`): por lo que se RECIBIÓ, en el mes de
  recepción. El destino suma el costo y el origen lo resta; el faltante lo absorbe el origen
  (solo se le acredita lo que llegó), así las dos puntas se cancelan y `companyCheck` no cambia.
  Producto → la tienda; insumo → la planta (si la sucursal no tiene esa mitad, a la otra). Por eso
  Bombero no necesita partirse en dos sucursales.
- Sin reparto por ahora (decisión del dueño): quien lo lleva va en la nota.
- **Pantalla en blanco (arreglado 30 oct 2026)**: las barras de abajo de los tres formularios usaban
  `AdaptiveContainer`, que llena la pantalla; en `bottomBar` tapaba todo y dejaba el botón arriba.
  Ahora usan `ui/AdaptiveBottomBar`. Nunca se había probado en dispositivo antes de esa fecha.

## Precio por escalón en las listas (oct 2026)

`PriceList.priceSteps` = tabla "precio al público → precio de la lista" (Q0.50 → Q0.40, Q1.50 → Q1.25). Nace porque el dueño piensa el precio del revendedor por escalón y ningún porcentaje da los dos (80% y 83.3%), y ponerle precio fijo a cada pan de Q1.50 es repetir lo mismo en muchos productos.

- **Cascada**: precio fijo del producto (`ProductPrice`) → escalón → porcentaje (`priceFactor`) → sin precio. Regla única en `model/PriceList.kt::listRulePrice` (redondea a centavos); la usan `resolveListPrices` (caja de revendedor + pedido del revendedor) y las pantallas de producto.
- Firestore: arreglos paralelos `priceStepPublicPrices` / `priceStepListPrices` (GitLive no guarda listas de objetos); se leen como `Double` o `Long`.
- El escalón se reporta como `PriceSource.LIST_FACTOR` ("regla de la lista"), sin etiqueta nueva en despacho/ventas.
- Despacho (`resolveWholesalePrice`): mira el escalón antes del porcentaje; el porcentaje sigue SIN redondear allí para no cambiar el valor de lo ya despachado.
- El grupo de precio ("Pan Q0.50") con escalón se cobra junto: todos sus panes caen en el mismo escalón.
- Pantalla de listas: textos en lenguaje del dueño ("¿Para quién es esta lista?", "Usarla cuando nadie eligió otra (★)") porque "tipo de canal" y "default" no se entendían.

### Pedido de la sucursal: traslado con día y viaje (17 oct 2026)

Lo que se hace para existencia (pan molde en Bombero, rosca y pan tostado en Calvario) no entra en
el pedido de producción (`Product.isOrderedFromPlant`, ver `produccion.md`): la sucursal lo **pide
como traslado** y va en el camión del reparto. Antes era en papel.

- **Nuevo estado `REQUESTED` ("Pedido")**, antes de `IN_TRANSIT`. La sucursal elige a quién se lo
  pide, **hoy/mañana** (`forDate`) y **1er/2º viaje** (`trip`); `requestedQuantity` por línea. No
  mueve stock. Pantalla `StockTransferRequestFormScreen` (FAB de Traslados → "Pedir a otra
  sucursal"): los productos "para existencia" asignados al origen salen de una vez con "Hay X en
  Bombero"; cualquier otro con "Otro producto". Solo productos, no insumos.
- **Quien lo tiene lo envía** desde el detalle: cada línea arranca en lo pedido y escribe lo que de
  verdad manda (`sendingRequest`). Desde ahí es el traslado de siempre (`send` sobre el mismo
  documento: costo, salida del stock, recepción contando). `send` vuelve a leer y choca si ya no
  está pedido, así dos toques no sacan el stock dos veces. Las líneas que van en 0 se quedan, para
  que la sucursal vea qué no le llegó ("Mandaron 2 menos").
- **"No se puede"** (origen, motivo obligatorio) o **"Cancelar pedido"** (quien pidió) usan
  `cancel`: un pedido sin enviar no movió nada, así que no hay regreso de stock. Avisos push a la
  otra punta en las cuatro acciones.
- **Quién**: pedir y cancelar el propio pedido, `RECEIVE_DISPATCH`/`SEND_STOCK_TRANSFER`/
  `MANAGE_FINISHED_STOCK` en la sucursal que lo necesita; mandarlo o rechazarlo,
  `SEND_STOCK_TRANSFER` en el origen. Sin cambios de reglas Firestore.
- **En el camión** (`carrierPlantIdOf`): si el origen tiene ruta propia, va en su camión; si no
  (Calvario no tiene camión), en el de la planta que lo tiene en su `deliveryRouteOrder`, que **pasa
  a recogerlo** ("Recoger en Calvario → Democracia"). Por eso Calvario tiene que estar en la ruta de
  Bombero (ícono de ruta en Reparto).
- **Tablero de Reparto**: tarjeta "Pedidos entre sucursales" en la sección de su viaje
  (`transfersForTrip`), aunque ese viaje no lleve notas. En una planta de un solo viaje cae en la
  sección 0. Late "Por mandar" al origen y "Por recibir" al destino; el dueño en supervisión no.
  Con filtro de etapa no se muestra. El tablero lee los traslados en vivo (3 días atrás, filtra
  por `forDate`).
- **Hoja del repartidor** (`DeliveryRunScreen`): la misma tarjeta, solo lectura. No se guarda en
  la hoja: se deduce de planta + día + viaje, así un pedido enviado tarde no obliga a rehacerla.
- Un traslado directo (sin pedido) sigue sin día ni viaje y no sale en Reparto.
- Pendiente: elegir viaje también en el traslado directo; aviso en el Home de pedidos por mandar.
- **Insumos en el pedido (19 nov 2026)**: el form de pedir solo listaba productos, así que Calvario
  no podía pedirle levadura a Bombero (enviar sí, porque `StockTransferFormScreen` tiene los dos
  tipos). Ahora "＋ Insumo" usa el mismo catálogo `isTransferable()` y presentación/suelto del envío;
  `requestedQuantity` va en la unidad del stock y `displayQuantity` guarda cómo se pidió
  ("2 Bolsa 1 lb"). `sendingRequest` borra esa etiqueta si quien manda cambia la cantidad (si no,
  "Enviado" mentiría). En el detalle, quien manda ve su stock del insumo (antes salía 0 siempre).
- **"Traslados y solicitudes" (19 nov 2026)**: el módulo del Home y la pantalla se llaman así; el
  botón dice "Traslado o solicitud" (si solo puede una cosa, "Nuevo traslado" / "Nueva solicitud").
  Los accesos directos se guardan por título: `HomeViewModel` traduce el viejo "Traslados".
  Verificado: el stock sale del origen al ENVIAR (también al aceptar una solicitud, mismo `send`)
  y entra al destino al RECIBIR, con lo contado. El Kardex del insumo ahora toma `balanceBefore`
  de lo que devuelve `updateBranchStock` (antes lo leía aparte, fuera de la transacción).
  La solicitud se puede pedir para cualquier día de la semana (hoy + 6, `REQUEST_DAYS_AHEAD`;
  pastillas "Hoy · Mañana · Sáb 22…"). El tablero de Reparto busca 8 días atrás
  (`TRANSFER_LOOKBACK_MS`) para que una solicitud hecha el lunes para el sábado ya enviada siga saliendo.
  Riesgo conocido sin resolver: si se corta a media salida/entrada (encabezado ya escrito), no hay
  `stockPending` ni reintento como en la recepción de despacho.

### Traslados: lista en vivo (16 oct 2026)

`StockTransferRepository.observeForBranches` escucha la colección y `StockTransferViewModel.loadList`
la colecciona en su propio `Job` mientras `StockTransferListScreen` está en pantalla
(`DisposableEffect` → `stopObservingList`). La sucursal que recibe ve aparecer el envío y el
origen ve cuándo lo recibieron sin salir de la lista. La versión en vivo no tiene tope de fecha
final (la lista vieja cortaba en "ahora + 1 min" y un envío nuevo quedaba fuera); los que siguen
en camino se muestran siempre. La llave del efecto incluye sucursales y permisos por los equipos
con PIN. El detalle sigue siendo lectura al abrirlo.

### Conteos sin cerrar del 3 al 6 nov (7 nov 2026)

Pacajá terminó de contar cuatro noches (3-6 nov) sin cerrar: el botón Cerrar pide la razón de
cada faltante que no es de grupo. Bombero dos veces (4 y 6 nov) se quedó con el cierre a medias.
Cerrar es lo único que corrige el inventario, y cada cierre aplica "contado − esperado" de SU
noche: un conteo viejo sin cerrar ya está adentro del siguiente, así que **nunca se cierra
tarde, se anula** (CLOSED + `voidReason`, sin tocar stock). `functions/tools/void-stale-counts-nov2026.js`
anuló 19 borradores el 7 nov (respaldo en `functions/tools/backup_void_counts_*.json`).

Arreglos:
- **Se arregla solo al abrir el conteo de la noche** (`settleStaleCounts` en `openOrResume`):
  borradores de días anteriores de la sucursal con más de 6 h. El más nuevo, si su cierre ya
  arrancó (ventana congelada), se TERMINA (`closeInternal(requireNotes = false)`; los
  movimientos tienen id fijo). Los demás se anulan.
- **Cierre en paralelo**: 8 panes a la vez (`CLOSE_PARALLELISM`), en serie dentro de un pan.
  Antes eran ~50 transacciones en fila.
- **Un conteo por sucursal y día**: id fijo `{branchId}_{countDate}`; encabezado y TODOS los
  renglones en una sola transacción (o queda completo o no queda nada). Los conteos viejos con
  id al azar se siguen leyendo por la consulta de sucursal + fecha.
  - Error del 7 nov (corregido 9 nov): la primera versión escribía los renglones uno por uno y
    "rearmaba" un conteo sin encabezado completo a los 2 min. Con internet lento Bombero quedó
    con 416 renglones (8 armadas encima). Se anuló sin tocar stock (`void-stale-counts-nov2026.js
    --before=2026-11-08`).
- **Aviso al Supervisor** (`functions/countReminders.js`, cada 15 min): conteo terminado o con
  cierre a medias que lleva 30 min sin cerrarse → notificación `COUNT_SHORTAGE` con permiso
  `VIEW_COUNT_SHORTAGES`, una vez por conteo (`unclosedNotifiedAt`). Los de más de 18 h no
  avisan (los anula el conteo siguiente). Lógica pura en `countUnclosed.js` con pruebas.

### Notas a clientes que no son sucursal (13 nov 2026)
Paches de Jardines y La Esperanza: los lleva el dueño o el repartidor, **fuera de la ruta**, y se les da crédito.
- `DispatchNote.isForCustomer` (destino CUSTOMER). En el empaque salen como una columna más con su nombre. Al cerrar el empaque quedan READY (no son de la planta ni se reciben en tienda).
- **Reparto**: no cuentan en "listas para cargar", no se ofrecen en el despacho del viaje ni en el form de hoja (`getNotesForRunForm`). La tarjeta dice "Cliente · …", el monto y "se entrega aparte". Tocarla (dueño, o con acceso a la planta y `MANAGE_DELIVERY_RUNS`/`DRIVE_DELIVERY`) abre "Entregar a X" con "¿Quién recibió?".
- **Entregar** (`DeliveryViewModel.deliverToCustomer`): primero `chargeCustomerDelivery` (domain): cargo SALE a la cuenta de crédito del cliente con id fijo `despacho_{nota}` (reintento = mismo cargo); la cuenta es `creditAccountId`, si no la del mismo nombre, si no se crea. Después `DispatchRepository.deliverToCustomer`: DELIVERED, recibido = empacado, "Recibió: X" en notas. No mueve inventario de tienda (lo producido nunca entró a la planta).
- **Resultado por sucursal**: `PlantResult.customerSales` ("Entregado a clientes (a crédito)") suma a la planta y a `companyCheck`.
- **Cobro**: en la cuenta de crédito, "Registrar pago" ahora pregunta "¿A dónde entra el dinero?" (caja general primero, bancos, o "a ninguna"). Con cuenta elegida escribe además un `TreasuryMovement` `CREDIT_COLLECTION` ("Cobro de crédito", id `cobro_{movimiento}`): entra directo a caja general sin pasar por una gaveta. Requiere `MANAGE_TREASURY` (reglas); sin acceso a tesorería el diálogo no muestra la opción.
- Datos: lista "Paches mayoreo" (escalón Q11→Q9, Q16→Q14), revendedores y cuentas creados con `functions/tools/create-paches-wholesale-clients-2026-11-13.js` y marcados con `flag-paches-customers-2026-11-13.js`.


### Empaque fluido: listener por día + líneas en vivo (19 nov 2026)

Marcar un pan congelaba la app 1-2 s. Causa: `observePackingViewForBranchDateShift` escuchaba la
colección **entera** de `dispatchNotes` (todas las de todos los días) y con cada cambio el
ViewModel volvía a bajar cada nota del turno con sus líneas (`getNote` × N). Un check dispara dos
cambios (línea + `packedUnits`/`updatedAt` del encabezado), y la deserialización corría en el hilo
principal. Ahora:
- encabezados filtrados por `productionDate` del día **en el servidor** (mismo filtro en
  `observeNotes` y `closePackingForBranchDateShift`);
- un listener de `lines` por nota, combinado en el repo; solo se rehacen si cambia QUÉ notas hay
  (`distinctUntilChanged` de ids + `flatMapLatest`), no con cada cambio de encabezado;
- el armado corre con `flowOn(Dispatchers.Default)`;
- el ViewModel ya no hidrata nada: usa lo que trae el flujo + `withPendingEdits()`.
UI: sucursales como pastillas (elegida en azul/blanco), agrupado por masa precalculado para todas
las notas (cambiar de sucursal es solo cambiar el índice), velo `LoadingOverlay` al cerrar turno.

### "Te queda poco" en el pedido de pan (23 nov 2026)

Lo que se hace para existencia (pan molde, miga, pirujo con ajo, rosca, espumillas, chiquiadores) se pide por solicitud y se les olvidaba. Lógica pura en `model/RestockReminder.kt` (`RestockReminderTest`).

- **Por producto** (form del producto, "Recordatorio a las sucursales", visible en todo lo de existencia y lo transformado): `restockReminderBelow` (0 = 10, `DEFAULT_RESTOCK_REMINDER_BELOW`) y `restockSenderDecides` ("La planta decide cuánto manda"; la miga siempre, `restockBySender`).
- **Paso 2 del pedido de pan** (`RestockReminderCard`, slot `restockPanel`): lo que la sucursal tiene bajo el mínimo, solo panadería, solo lo que tiene asignado o ya tuvo existencias, y nunca a la planta que lo guarda (ahí es su pedido de producción). Con cantidad = campo; la planta decide = interruptor "Pedir". Si ya hay una solicitud sin enviar con ese producto: "Ya lo pediste (folio)". La encargada elige el viaje (si la sucursal recibe en uno solo, ese).
- **Al enviar el pedido** (`StockTransferViewModel.requestRestock`): una solicitud REQUESTED por planta (`restockRequestsFor`), para el día del pedido, con el mismo aviso push a la planta. No toca el pedido de producción, así que no aparece en la lista del panadero.
- **"La planta decide"**: `StockTransferLine.senderDecides` (arreglo `lineSenderDecides` en 1/0), `requestedQuantity` 0; `request`/`send`/validación lo aceptan; en el detalle "Pidieron: lo que decidas mandar" y el campo arranca vacío.
- **Nada se acepta solo**: sigue PEDIDA hasta enviar y recibir. Hoy, el tablero de Reparto y la hoja del repartidor también muestran las solicitudes de días anteriores sin enviar en su viaje (`ridesOnDay`, `isOverdueRequest`), con "Atrasado: era para …".
- **"Te lo están pidiendo" en el pedido de la planta** (`PlantDemand`, `plantDemandFor`, `StockTransferViewModel.loadPlantDemand`): en el pedido que la planta se hace a sí misma, cada producto de existencia muestra "Te piden: Democracia 20 · Pacajá (lo que decidas)" con las solicitudes sin enviar que salen de esa planta (varias de una sucursal se suman). Solo insiste (tarjeta `PlantDemandCard` arriba y texto naranja en la fila) si después de mandar lo pedido le queda menos de su mínimo (`plantStockMinimum`, o el de recordatorio si no tiene); si le alcanza la fila dice "te alcanza". El saldo es el del producto mismo (pirujo con ajo), no el del original.

### Pedir, mandar y recibir por bolsa / cajita (24 nov 2026)

Decisión del dueño: lo que se hace en Calvario (espumillas, chiquiadores, galletas de mantequilla,
rosca de panela) **se embolsa en Calvario** y las sucursales lo piden **por presentación** (bolsa,
cajita, bolsa pequeña): pensar en unidades se les hacía difícil. **El inventario sigue en unidades
del pan base** (una sola existencia; la venta de la cajita baja 13, la bolsa 5). Se descartó
inventario por presentación: obligaba a "desarmar" una bolsa para hacer cajitas, el conteo tendría
que llevar dos existencias del mismo pan y lo vendido suelto no tendría de dónde salir.

- Modelo puro `model/PackCount.kt` (`PackCountTest`): `PackOption` (presentación activa del pan,
  de la más grande a la más chica), `PackCount`, `packsLabel` ("2 cajita x13 + 4 bolsa x5"),
  `encodePacks`/`decodePacks` (un texto por línea: GitLive no guarda listas de objetos).
- `StockTransferLine.requestedPacks` / `packs` → `lineRequestedPacks` / `linePacks` en el doc.
  `requestedQuantity` y `quantity` siguen siendo la suma en unidades: stock, costo, Kardex y
  faltantes no cambian. `sendingRequest` arma `displayQuantity` con lo mandado en bolsas.
- UI compartida `ui/PackQuantity.kt`: `PackStepperEditor` (− N + por presentación, sueltas
  opcional) y `PackCountDialog`.
- Dónde: solicitud (`StockTransferRequestFormScreen`, sin sueltas), "Te queda poco" del pedido de
  pan (`RestockReminder.packs`, `requestRestock(…, packs)`), enviar una solicitud (arranca en lo
  pedido, con sueltas), envío directo (`StockTransferFormScreen`), recibir ("Contar en bolsa"),
  y "Te lo están pidiendo" (`PlantRequest.packs`). `StockTransferUiState.packOptions` se arma del
  catálogo completo (la lista `products` no trae presentaciones); quien recibe usa
  `ensurePackOptions`.
- Conteo del lote: botón "Contar en bolsa" en la hoja de conteo (`RegisterProductionSheet`) y
  "Bolsas" en Completar lote, para lo que se cuenta embolsado (espumillas 954 por receta).
- Solicitudes viejas (sin bolsas) se siguen leyendo en unidades.

### Un solo despacho para la sucursal de un solo viaje (26 nov 2026)

Pacajá recibe solo en el 2º viaje, pero Bombero le hornea en los dos turnos (2-3 panes que
el turno de día no hace salen de noche). Cada lote arma su nota, así que le llegaban **dos
despachos** en el mismo camión: dos firmas, dos conteos, dos tarjetas.

**Decisión: unir lo que la gente ve, no los documentos.** La nota sigue amarrada a su lote
(`lotId`/`shiftId`): de eso dependen el empaque por turno, el cuadre de la planta, "Ajustar
pedido", anular, sacar a tienda y el desglose del reparto por turnos. Fusionar documentos
obligaba a tocar todos esos caminos y que el empacador de noche llenara una nota del otro
turno. Lo que se perdió: no hay un número único de despacho; si algún día se necesita un
folio único, es la fusión de verdad (cara y riesgosa).

- **Regla pura** en `model/MergedShipment.kt` (tests `MergedShipmentTest`): `shipmentKey` =
  planta + sucursal + día, solo si la sucursal tiene `receivesOnlyInTrip` 1 o 2. No se juntan
  clientes, paches, la nota de la propia planta ni canceladas. `combineShipment` suma líneas,
  unidades, canastas y valor; **manda la nota más atrasada** (estado y id de la tarjeta): si
  lo de día sigue en empaque, el envío está en empaque y tocarlo lleva a ESE turno.
- **Configuración = el mismo ajuste de la sucursal** ("¿En qué viaje recibe el pan?"). No hay
  interruptor aparte: no existe el caso de recibir en un viaje y querer dos despachos.
- **Recepción** (`DispatchNoteReceiveScreen` + `loadReceptionGroup`): siempre trabaja con un
  envío (de una nota en el caso normal, un solo camino). Lista de llegada y conteo únicos,
  llaves `noteId|lineId` (dos notas pueden repetir ids de línea); si el mismo pan viene en
  dos notas, la línea lleva el turno. Por detrás `acknowledgeArrival`/`confirmReception`
  llaman al repositorio **nota por nota**; las canastas que llegaron se reparten con
  `splitBasketsArrived` (faltante a las últimas). Si una nota falla, las demás igual entran y
  "Reintentar" solo completa las que faltan (el repositorio ignora las ya recibidas).
- **Tablero**: una tarjeta por envío con "Un solo despacho: noche + día". La hoja "Despachar
  viaje" ofrece el envío como una parada que **sube completa o no sube** ("Falta empacar lo
  de día") y despacha todas sus notas listas.
- **Hoja de reparto** (`DeliveryRunScreen`): `groupRunStops` = una parada por sucursal en ese
  camión, con o sin restricción de viaje.
- **Empaque**: el turno de día ve arriba "Pacajá: va en un solo despacho con lo de noche
  (N productos, X u, canastas) · lista" (`earlierShipmentParts`, se lee junto con el faltante
  de turnos anteriores; `receivesOnlyInTrip` se lee una vez por sesión).
- El detalle (`DispatchNoteDetailScreen`) y la cadena de entrega siguen por nota: son la vista
  del documento.

### Auditoría del pan (26 nov 2026)

El dueño quería ver por sucursal en qué paso se pierde el pan, **a cualquier hora del día**
(a mediodía con el pan en camino, no solo de noche) y dejar constancia de que lo revisó.
Primero se probó como stepper horizontal encima de "Pedido vs. recibido": en celular se veía
apretado y el detalle quedaba lejos. Se quitó de ahí (el reporte quedó como estaba) y es un
**módulo propio, "Auditoría del pan"** (Inventario), con `VIEW_COUNT_SHORTAGES`.

- **Pantalla del día** (`BreadAuditDayScreen`): todas las sucursales que venden, una tarjeta
  cada una con estado y en qué paso falló. Orden (`sortForAudit`): faltante sin revisar →
  revisada con novedades → en curso → cuadra → revisada → "sin pedido" en una línea al final.
  Siempre vuelve a leer al entrar y dice "Actualizado a las 12:34".
- **Pantalla de la sucursal** (`BreadAuditBranchScreen`): recorrido vertical de arriba hacia
  abajo; lo que cuadra en una línea, lo que no con su causa y quién estaba; tocar un paso abre
  una hoja desde abajo con productos y motivos. Pestaña **Por producto**: cada pan con
  Pedido · Lote · Empacó · Contó · Inventario y en rojo la celda donde empezó a faltar
  (`buildProductTrails`); "…" = todavía no llega. Tarjeta del conteo de la noche aparte.
  "Marcar revisado" fijo abajo.
- **Seis pasos** (`model/DeliveryJourney.kt::buildDeliveryJourney`, tests `DeliveryJourneyTest`):
  ① Pedido → ② En el lote → ③ Empacado → ④ Canastas → ⑤ Contado → ⑥ Entró al inventario.
  Cada paso compara contra el anterior **solo lo que ya pasó por él**: lo que va en empaque,
  en camino o sin contar es "en curso", nunca faltante — por eso sirve a mediodía.
  Tono "ajustado" = decisión, no pérdida (bandejas completas, "No hacer", traspaso entre
  sucursales, nota cancelada). ③ reusa `chainLineOf`/`firstBreak` (producción vs empaque);
  ⑤ separa Camión / Dentro de la canasta con `basketCheck`; ⑥ compara los RECEPCION del Kardex
  de cada nota contada (`getReceptionStockByProduct`) y marca `stockPending` (caso Calvario →
  Bombero del 17 nov). Lectura fallida = "sin dato", no faltante.
- **En qué va** (`auditProgressOf`): la nota MENOS avanzada manda; canceladas no cuentan.
- **El conteo de la noche NO es paso ⑦**: mezcla lo que ya había, ventas y mermas. Es un
  problema aparte en la lista ("Conteo de la noche −Q38.50") y tarjeta tocable al conteo.
- **Revisado** (`breadAudits/{fecha}_{sucursal}` + historial en `entries/`, `BreadAuditReview`):
  guarda nota, quién, a qué hora y una **firma** de cómo estaba (`auditSignature`: perdido +
  en qué va + faltante de la noche). Si después cambia (llega, se cuenta, aparece faltante),
  la tarjeta dice "Hay novedades desde tu revisión de las 12:30" y vuelve a subir. Revisar
  otra vez agrega una entrada; el historial no se reescribe. Entrada antes que encabezado.
- **Regla**: `breadAudits` solo con `VIEW_COUNT_SHORTAGES` (leer y escribir), no se borra
  (encabezado ni entradas); prueba en `rules-tests`. Sin publicar la regla la app funciona
  igual (la regla genérica deja a cualquier miembro), solo que sin el candado.
- **Lecturas por apertura**: pedidos del día (rango), sus líneas y notas (por `sourceOrderId`),
  líneas de cada lote, una consulta al Kardex por nota contada, conteos del día
  (`getCountsForDate`, igualdad de `countDate`) y revisiones del día (igualdad de `date`).
  Del orden de cientos a ~1,500 documentos en un día completo; refrescar repite la lectura.
- **Quién hizo qué** (27 nov): cada paso lista personas con rol (`JourneyPerson`): Pidió
  (pedido), Armó el lote / Inició / Cerró (encabezado del lote), Empacó, Llevó (piloto de la
  hoja de reparto) y Firmó la llegada, Contó. Antes salía "María Angélica, Obed, Fernando" sin
  decir quién hizo qué. Lecturas extra: un `getLot` por lote y un `getRun` por hoja.
- **Por turno** (`ShiftSlice`): si las notas vienen de más de un turno (Bombero noche/día),
  cada paso menos el Pedido trae un renglón por turno con su número, diferencia y gente; el
  titular de la lista dice el turno ("Empacado · Producción · Día") y Por producto dice
  "Faltó en el turno Noche" (`ProductTrail.breakShifts`). Se arma con el mismo
  `buildDeliveryJourney` sobre las notas de cada turno (`splitByShift = false`).
- **Enlaces** (`JourneyLink`): la hoja de cada paso abre su documento: pedido, lote, nota de
  despacho (empaque y recepción viven en la misma nota) u hoja de reparto.
- **Conteo de la noche en solo lectura** (`NightCountAuditScreen`, `buildNightCountView`): la
  pantalla del conteo es la de la encargada, con casillas. La de auditoría pone arriba lo que
  de verdad faltó (con razón, nota y valor) y aparte, plegado, el **pan de grupo que cubrió la
  caja**: su diferencia es venta repartida al cerrar (`soldAsGroup` + pan de colaborador + de
  platillos), no faltante. Solo lo que la caja no cubre (`wasteQuantity`) cuenta como faltante,
  igual que `totalShortageValue`.
- Pendiente: vista por semana/mes de sucursal × paso en quetzales.
