# POS, control de cajas, créditos y anticipos

> Detalle movido desde CLAUDE.md. Leer antes de tocar este módulo.

### POS: venta por grupo de precio ("Pan de Q0.50")

La mayor parte del pan cuesta Q0.50 (francés, sheca, pirujo…). Con cola en el mostrador, que la
cajera elija el tipo de cada pan es lento **y además da un dato malo**: con prisa toca lo primero
que ve. Una `POSCategory` con `sellAsGroup = true` se cobra como un solo botón: se teclea cuántos
panes, no cuáles, a `groupUnitPrice`. `groupLabel` es el nombre en ticket/carrito/reportes
(`groupDisplayName`) porque el `name` es el del chip y puede ser corto ("0.50").

**La venta NO descuenta ningún producto; lo reparte el conteo de cierre (`BreadCount`).** La
línea va con `productId = null` + `quickGroupId` (campos que ya existían del diseño viejo) y el
encabezado de la venta denormaliza `groupIds`/`groupUnits` en arreglos paralelos, para que el
conteo lea solo encabezados. Al cerrar, `allocateGroupSales` (`model/GroupSaleAllocation.kt`,
tests en `GroupSaleAllocationTest`) reparte lo vendido de cada grupo **en proporción al faltante**
de cada pan (mayor residuo, nunca pasa el faltante), escribe un `VENTA` por producto y solo el
resto como `MERMA`. El reparto por tipo sale del conteo físico, que es un hecho, en vez de lo que
tocó la cajera — por eso es más exacto que obligar a elegir.

- **Depende de que la tienda cuente todos los días.** Confirmado con el dueño. La ventana de ventas
  va del `closedAt` del conteo cerrado anterior de la sucursal hasta el cierre de éste
  (`groupSalesWindow`): un día sin contar se acumula al siguiente, no se pierde.
- **Antes de esto, todo faltante del conteo era merma** (`difference < 0`). Ahora la merma real es
  `BreadCountLine.effectiveWaste` (`wasteQuantity`, null en conteos viejos → cae al faltante
  entero), y `aggregateMermasForMonth` y la razón obligatoria del formulario usan eso: la
  encargada no tiene que justificar 150 francés que se vendieron.
- **El pan de grupo NO pide razón (nov 2026).** Aun después del reparto quedaba un resto por pan
  (faltante − cobrado) y el formulario pedía razón en cada francés/sheca: siempre falta pan de
  Q0.50 y la encargada no sabe qué tipo fue. Ahora la tarjeta del grupo es un **cuadre**: vendido
  según caja (+ colaboradores) contra vendido según el conteo (lo que falta del estante), con
  "Cuadra" / "Faltan N sin cobrar (Q)" / "Se cobraron N de más". Al cerrar, ese resto se escribe
  igual como MERMA (el stock tiene que quedar en lo contado) con razón automática
  `BreadCountReason.FALTANTE_GRUPO` ("Pan de grupo sin cobrar"), así el reporte de mermas lo
  separa de lo vencido/dañado. Los productos que no son de grupo siguen pidiendo razón.
- **Nombre del pan en el conteo = el del catálogo (nov 2026).** `finishedStocks.productName` es una
  copia que no se entera de un renombre. El conteo toma el nombre de `products` al crearse
  (`currentProductNames`), la pantalla lo sobrepone a las líneas ya abiertas (`productNames` en el
  ViewModel) y `closeCount` también lo usa, así el Kardex del cierre (y con él el stock) queda con
  el nombre nuevo.
- **Vendido de más que faltante** (`unexplainedGroupUnits`): entró pan sin registrar o el conteo
  está mal. Se avisa y no se inventa movimiento.
- VENTA y MERMA del mismo pan van **en serie**: `applyMovement` lee-modifica-escribe.
- **Solo entran productos cuyo `salePrice` = `groupUnitPrice`**: el precio del grupo nunca
  contradice el catálogo.
- Los panes de un grupo **no salen sueltos en "Todos"** del POS (invitaría a buscar el tipo, que es
  justo lo que se evita), y el POS arranca con el grupo seleccionado. En el resumen diario de
  ventas entran con clave `groupSaleKey` (`grp_<id>`) para que el reporte no los pierda.

**"Todos" va ordenado por lo más vendido** (unidades de los últimos 30 días de `salesDaily`,
en caché por sucursal y día en `POSViewModel`) y cada grupo de precio sale ahí como una ficha
más (`GroupTile`), que pregunta cuántos.

### Control de cajas: horarios de cuadre y bitácora (Fase A, 2026-09-29)

El dueño quiere detectar a quien cuenta dinero fuera de hora: ver cuánto se lleva vendido es
contar sin autorización. Decisiones tomadas con él:

- **La barra del POS solo dice cuántas ventas** ("45 ventas"), nunca el monto. Lo vendido se ve
  al cierre. En vez del usuario (la tablet de cada caja tiene UN solo usuario para todas las
  cajeras) muestra el colaborador que abrió.
- **El cierre NO es a ciegas**: muestra cuánto debería haber, porque las cajeras cuadran entre
  ellas en el cambio de turno y necesitan saber si cuadró. Lo que se controla es CUÁNDO.
- **Horarios de cuadre por caja, no por sucursal** (`CashRegister.closeSchedules` "HH:mm" +
  `closeToleranceMinutes`, editables en el formulario de la caja): en una sucursal cada caja
  cuadra a su hora. Sin horarios = sin control. `isWithinCloseSchedule` (con ventana que cruza
  medianoche) y `closeScheduleLabel` en `model/CashAudit.kt`, tests en `CashAuditTest`.
- **Entrar a la pantalla de cierre ya queda en la bitácora** (`enterCloseScreen`), se cierre o
  no — la pantalla muestra lo esperado. Fuera de horario, además: push al dueño
  (`NotificationType.CASH_CLOSE_OUT_OF_SCHEDULE`, `requiredPermission = VIEW_CASH_AUDIT`, tap →
  `NotificationTarget.CASH_AUDIT` con la sucursal) y un diálogo "¿Seguro que harás el cierre en
  un horario que no es el habitual?" con "Volver".
- **Quién**: colaboradores (`Employee`), no usuarios de la app. `EmployeePickerField` al abrir
  ("¿Quién abre la caja?", obligatorio) y al cerrar ("¿Quién recibe la caja?", con "Nadie: es el
  cierre del día"). `CashSession.openedByEmployee*/receivedByEmployee*/closedByUser*`; van en
  `toMap()` porque `closeSession` reescribe la sesión.
- **Bitácora** (`companies/{c}/cashAuditEvents`, solo se agrega; `presentation/cashaudit/`):
  módulo "Bitácora de cajas" en Administración con permiso `VIEW_CASH_AUDIT`, por sucursal y
  día, fuera de horario en rojo y filtrable. Eventos: OPEN, CLOSE_SCREEN, CLOSE (esperado,
  contado, diferencia, quién abrió → quién recibe).
- **Fase B (hecha): la caja es una cadena de turnos** (`model/CashHandover.kt`, tests en
  `CashHandoverTest`). Al cerrar: retiro opcional (permiso `WITHDRAW_AT_CLOSE`, no más de lo
  contado) y `shiftHandover` calcula lo que se entrega — efectivo contado menos retirado, y los
  vouchers de tarjeta y transferencias ACUMULADOS (recibidos + cobrados en el turno): pasan de
  turno a turno como efectivo y se recogen al final del día. `recordHandover` (escritura parcial)
  lo guarda en la sesión cerrada (`closingWithdrawal`, `carriedOut*`, `handoverRecorded`).
  - **Si alguien recibe**, `closeSession` abre SOLO el siguiente turno de la misma caja con
    `openingBalance` = efectivo entregado, `carriedInCard/Transfer`, `previousSessionId` y el
    colaborador que recibe; la pantalla va directo al POS de ese turno (`onHandedOver`).
    **El turno nuevo es del equipo que operaba la caja** (`nextShiftAccountId` = `cashierId` de
    la sesión cerrada), no de quien cuadra: fix del 3 nov 2026. Antes, si el dueño cuadraba
    desde su celular y escogía a la cajera, el turno nacía con la cuenta del dueño: su celular
    entraba a vender y la tablet lo veía ajeno ("Cerrar caja"). Pasó en Salida el 2 y 3 nov. Si el
    turno queda en otro equipo, quien cuadra vuelve a la lista (no entra al POS). Revisión:
    `functions/tools/inspect-misowned-sessions.js`.
    El POS de la tablet escucha su sesión: si la cierran desde otro equipo, vuelve solo a la
    lista de cajas (`onSessionClosedElsewhere`) con el aviso "X cuadró la caja y se la entregó
    a Y. Toca «Continuar»". Flujo del cuadre a media jornada: el dueño cuadra desde su celular,
    retira, entrega a la cajera → la tablet regresa a la lista → "Continuar" con el fondo nuevo.
  - **"Nadie" (cierre del día)**: lo que queda es para mañana. La primera apertura de esa caja
    muestra "Se dejaron Q X" (`loadOpeningExpected` → `expectedOpeningCash` del último cierre con
    entrega) y la diferencia en vivo; se guarda en `openingExpected` y la bitácora la anota
    ("Al abrir faltaban Q…"). El cierre automático de cajas olvidadas también registra entrega.
  - El detalle de un turno cerrado (`ShiftHandoverCard`) lista cada cobro con tarjeta y
    transferencia (hora, factura) — de qué turno es cada voucher — y qué entregó o retiró. Solo
    cerrado: abierto diría cuánto se lleva vendido.
  - **Cierre del día con la cadena (26 oct 2026)**: antes sumaba `countedCash`/`expectedCash` de
    todos los turnos y con entrega en la misma caja contaba dos veces el efectivo que pasó.
    Ahora `model/DailyCashClose.kt::dayCashTotals`: lo que hay en gavetas = `carriedOutCash` del
    último turno de cada caja (el que ningún turno tiene como `previousSessionId`), ya sin lo que
    salió al banco/retiro al cerrar; diferencia = suma de las de cada turno; esperado = gavetas −
    diferencia. Lo que salió al cerrar turnos se muestra aparte. Tests en `DayCashTotalsTest`.
    Los `DailyCashClose` ya guardados no se recalculan.
  - **El "Cierre del día" dejó de existir como pantalla (26 oct 2026, decisión del dueño)**: pedía
    repartir otra vez el efectivo entre "queda" y "se lleva el owner", pero lo que la caja espera
    al abrir sale de `carriedOutCash` del "Cerrar caja", así que sacar dinero ahí dejaba faltante
    la apertura siguiente. Ahora es **Reportes → Resumen de cajas**
    (`presentation/reports/CashDaySummaryScreen.kt`, ruta `reports/cashDay`), solo lectura: por
    sucursal y día (flechas, no pasa de hoy), totales de venta, al banco/retirado al cerrar, lo que
    quedó en gavetas y diferencias; abajo cada turno por caja (efectivo, vouchers, transferencias, PedidosYa, entrega) y
    tocarlo abre el detalle. Incluye cajas abiertas (solo ventas). Retirar y dejar caja chica se
    hace SOLO en "Cerrar caja" del último turno ("Nadie: es el cierre del día"). El permiso
    `MANAGE_DAILY_CASH_CLOSE` se conserva (ver el resumen + cerrar caja ajena en el POS); el aviso de
    caja olvidada lleva a "Punto de venta". `closeDay` y la colección `dailyCashCloses` quedan sin
    uso (los de antes se pueden leer); la apertura ya no tendrá denominaciones sugeridas de ahí.
  - **Cuadre de lo que no es efectivo al cerrar (26 oct 2026, primer día real en Democracia)**: el
    cierre solo contaba efectivo y la encargada creyó que el esperado incluía los vouchers (el
    fondo hacía que se pareciera al total vendido). Ahora la tarjeta "Lo que no es efectivo" pide
    **suma de vouchers** (contra `expectedCardNow` = `carriedInCard + totalCardSales`, incluye
    anuladas: el voucher se queda), **transferencias revisadas en el banco** (contra
    `expectedTransferNow`) y **lo que dice la app de PedidosYa** (contra `totalPedidosYaSales`; no
    pasa de turno). Cada uno es obligatorio si se cobró algo con ese método; si no, "(si hay)": un
    cobro registrado con otro método sale como sobrante. Se guarda en la sesión
    (`NonCashCount` → `countedCardVouchers`, `countedTransfers`, `countedPedidosYa`; null = no se
    ingresó, distinto de 0), sale en el detalle, en Resumen de cajas y en la bitácora. Lógica en
    `CashHandover.kt` (`closeCountDifference`, `closeCountProblem`), tests en `CashHandoverTest`.
    Hubo un campo "cierre de lote de la terminal" opcional; el dueño lo quitó el mismo día por
    sobrar (`terminalBatchTotal` ya no se lee).
  - **Fondo para mañana (26 oct 2026)**: al elegir "Nadie: es el cierre del día" la pantalla
    pregunta "¿Cuánto efectivo se queda para mañana?" (obligatorio, `leftForTomorrowProblem`) y
    lo demás es el retiro/depósito (`closingWithdrawal`). Entregando a otro turno sigue el retiro
    opcional. El primer día cerró una colaboradora sin `WITHDRAW_AT_CLOSE` ni `BANK_DEPOSIT`: la
    pantalla escondía el retiro sin decir nada y todo quedó para mañana. Ahora, sin esos permisos,
    avisa en rojo que todo se queda en la gaveta y qué permiso hace falta.
- **Fase C (hecha oct 2026, sin probar en dispositivo): depósitos al banco con boleta**
  (`model/BankDeposit.kt`, `companies/{c}/bankDeposits`, plana; tests en `BankDepositTest`). La
  meta del dueño: que todo el dinero termine en el banco y nadie retire.
  - **Dos pasos**: el dinero se descuenta al SALIR de la gaveta (si se esperara la boleta, la caja
    descuadra mientras la cajera está en el banco) y la boleta se adjunta al volver: foto
    obligatoria (cámara), número y monto que dice. Monto de boleta ≠ lo que salió → rojo + aviso.
  - **A medio turno**: menú del POS "Depositar al banco" (permiso `BANK_DEPOSIT`; en la tablet lo
    necesitan la cuenta y el colaborador). Crea el depósito PENDING y después un `CashMovement`
    `BANK_DEPOSIT` (signo −, no es gasto) con `sourceBankDepositId`; si el movimiento falla, el
    depósito queda CANCELLED. Tope: el esperado de la gaveta.
  - **Al cerrar**: el campo de retiro tiene "Depositar al banco" (por omisión) / "Retiro" (solo con
    `WITHDRAW_AT_CLOSE`). Al banco usa el mismo `closingWithdrawal` (ya descuenta de lo que se
    entrega) y la sesión guarda `closingBankDepositId`; no hay movimiento.
  - **PIN de quien lo lleva** (decisión del dueño): si la tablet usa PIN (`carrierMustConfirm` =
    `operatorEmployeeId` no vacío), quien lo lleva escribe SU PIN, aunque sea quien abrió la caja.
    `verifyCarrier` llama a `verifyPin` ANTES de cualquier escritura (a medio turno y al principio
    de `closeSession`); el depósito guarda `carrierConfirmedWithPin` y la tarjeta dice "(con PIN)".
    El error del PIN se muestra dentro del diálogo (`bankDepositError`).
  - **Bloqueo**: no se cierra un turno mientras la CAJA (por `registerId`, de cualquier turno)
    tenga depósitos PENDING — así el depósito del cierre de anoche bloquea el primer cierre de
    hoy. Se destraba adjuntando la boleta o con "No tengo la boleta" + motivo (NO_SLIP, aviso al
    dueño). Chequeo en `goToClose` del POS, en la pantalla de cierre y en `closeSession`.
  - **Visibilidad**: ícono de banco con número en la barra del POS mientras falte boleta; tarjeta
    "Depósitos al banco" (miniatura, toque = zoom) en el cierre y en el detalle de la caja
    (abierta o cerrada; ahí también se adjunta). Push `NotificationType.BANK_DEPOSIT` y bitácora
    (`BANK_DEPOSIT_OUT/SLIP/NO_SLIP`) en los tres momentos.
  - Foto en Storage `companies/{c}/bankDeposits/{id}.jpg` (`BankSlipImageUploader`; ya cubierto
    por las reglas). `bankDeposits` está en `isHistory` (no se borra) — regla en el repo.
  - **No hecho**: aviso automático "lleva N horas sin boleta" (requiere función programada) y
    "visto en el estado de cuenta" por parte del dueño.

### "Retiro de administración" con código (21 dic 2026, sin desplegar ni probar en dispositivo)

Antes "Entregar efectivo al dueño", con el nombre de quien se lo llevó escrito a mano: cualquiera
podía sacar dinero a nombre del dueño. Ahora son tres pasos (`CashPickupDialog`): escoger al
administrador → el código de 6 números que le llega a SU teléfono → cuánto.

- **Administradores** = cuentas OWNER/ADMIN activas que no son de equipo (`cashPickupAdmins`), no
  colaboradores. Si quien está en la caja con su propia cuenta es quien se lo lleva, no hay código.
- **El código no va por la campana**: `notifications` la lee toda la empresa, también la tablet.
  Vive en `cashPickupCodes/{uid}` (raíz; solo lo lee esa cuenta, solo lo escribe el servidor) y
  `functions/access/cashPickup.js` manda el push directo a los aparatos de esa persona. La tablet
  nunca recibe el código, solo `solicitudId`.
- **Respaldo del push**: la app del administrador escucha su documento (`listenForCodes`) y le
  muestra el código en pantalla. Hace falta: en Android el push no suena con la app abierta, y
  iPhone y web no lo reciben.
- Vence en 10 min, un solo uso, 5 fallos lo queman, 30 s entre un código y otro. Pedir otro deja
  sin valor el anterior.
- `deviceTokens`: por regla, un aparato se registra solo a nombre de su propia sesión; si no, una
  tablet podría apuntarse como teléfono del dueño. **El código le llega a TODO aparato con la
  cuenta del administrador abierta**: no dejarla abierta en una tablet de sucursal.
- Necesita internet (el resto de la caja no).
- El movimiento guarda `receivedByUserId`. La tesorería no cambió: anotado por la cajera queda "en
  camino" hasta Recibí, porque el código dice quién se lo llevó, no cuánto contó.
- El control vive en la app: las reglas no exigen el código para escribir un `WITHDRAWAL`.
- Qué aparatos tiene cada administrador: `functions/tools/inspect-admin-devices.js` (solo lectura).

### POS: carrito a la derecha en tablet horizontal

- `POSScreen` pasa a dos columnas (catálogo | `CartPanel`) con **ancho ≥ 840dp y en
  horizontal**. Antes el umbral era 1000dp y una tablet de 11" en horizontal (≈900–1000dp, menos
  con "tamaño de pantalla" grande) caía al diseño de teléfono: sin carrito a la derecha. En
  vertical sigue el diseño de teléfono (barra azul + hoja del carrito).
- El carrito tiene **ancho propio** (28% del ancho, entre 280 y 340dp) y el catálogo toma el
  resto; con reparto por peso quedaba en ~200dp a 840dp. A 330–400dp se veía muy ancho en la
  tablet de 11" (probado en tablet).
- Junto al carrito las fichas bajan a **96dp de mínimo** (`ProductGrid.minTileWidth`; 118dp en
  la vista de teléfono) para que quepan 6 por fila, como antes del cambio.

### POS: diálogo de cobro (`PaymentDialog`)

- **En pantalla ancha (≥840dp, tablet horizontal) va en dos paneles**: izquierda "cómo paga"
  (método, le dieron, montos rápidos, billetes, vuelto) y derecha "del cliente" (factura
  ARRIBA, anticipo, descuento de colaborador) con el botón de cobrar al pie. En una columna de
  560dp la factura quedaba al fondo y había que desplazarse para llenarla. En teléfono sigue
  en una columna, con la factura justo después del método.
- **El NIT se consulta con el botón "Buscar"** (o la tecla buscar del teclado), no a cada tecla:
  buscar a medio escribir gastaba consultas y cambiaba el nombre mientras se tecleaba. Teclado
  `KeyboardType.Ascii` (fila de números + letras, por la K). Campo angosto con el botón al lado.
- **Acuse animado** (`SaleSuccessDialog.kt`): el ✓ entra con rebote y el vuelto cuenta hasta su
  valor. Imprimir muestra "Imprimiendo ticket…" con barra al menos `MIN_PRINTING_FEEDBACK_MS`
  (1.6 s: la térmica responde en medio segundo y un parpadeo no se leía) y después "Ticket
  impreso" (`POSUiState.printedAt`).
- **Un toque = un cobro** (1 nov 2026). Un doble toque en "Cobrar" registraba la misma venta dos
  o tres veces. En 10 días hubo 10 casos, con ventas iguales a 2–97 ms y `checkoutId` distinto,
  en Bombero, Almolonga y Democracia. El segundo toque llegaba antes de que el diálogo se
  cerrara, y `isCheckingOut` se marcaba dentro del `launch`, así que el carrito seguía lleno.
  Hay dos guardas:
  - `PaymentDialog` tiene un `confirmed` local que desactiva el botón al primer toque.
  - `confirmSale` sale de inmediato si `isCheckingOut` está en true, y lo marca **antes** de
    lanzar la corrutina.

### POS: un cobro, varias ventas (cuenta del restaurante en el carrito) + "Último cobro"

Una cuenta de ComandaYa pendiente se puede **cobrar ahora** (lo de siempre: el dinero entra a
esta gaveta) o **agregar al carrito** para cobrarla junto con el pan: un solo pago y un solo
vuelto. Al confirmar, primero se recibe la cuenta (`collectPendingSale` con `CheckoutPayment`)
—si otra caja ya la recibió, se corta antes de mover inventario— y después se crea la venta de
panadería. Todas las ventas del cobro llevan el mismo `checkoutId`, `checkoutTotal`,
`tenderedAmount`, `changeAmount` y billetes, porque lo que se reclama es el cobro.

- Cobrada desde el carrito, la cuenta toma el **método del cobro** (se vacía el
  `paymentBreakdown` de ComandaYa): el cliente pagó en esta caja.
- Solo se ofrece sumar al carrito una cuenta **toda en efectivo**: si en el restaurante ya se
  pasó tarjeta, cobrarla otra vez le cobraría dos veces al cliente.
- Si otra caja recibe una cuenta que está en este carrito, el listener la saca y avisa.

**"Último cobro"** (ícono de reloj en la barra del POS): cuánto se cobró, cuánto dieron,
cuánto vuelto y **con qué billetes**, con flechas a los 10 anteriores. Los billetes salen de los
chips que la cajera toca en `PaymentDialog` (`billValues`/`billCounts`); si teclea el monto van
vacíos, a propósito: no se inventa con qué pagaron. Los cobros de este aparato viven en memoria;
si la app se reinició se rearman de las ventas de la sesión (`checkoutsFromSales`, test en
`CheckoutRecordTest`), sin el detalle de productos.

**Un producto está en una sola categoría** entre las que comparten sucursal
(`productCategoryConflicts`; vacío = todas). El formulario esconde los ya usados, con buscador y
un "Mover aquí" explícito que lo quita de la otra al guardar. `saveCategory` revalida contra lo
guardado: un producto en dos grupos dejaría sin saber a cuál repartirle la venta.

### Créditos — cuentas por cobrar y adelantos (reemplaza el cuaderno)

`CreditAccount` (`companies/{c}/creditAccounts`) es QUIÉN debe: persona, institución (el
colegio) o colaborador. La deuda es de la cuenta; una institución tiene **personas
autorizadas** (arreglos paralelos en el doc) y cada cargo anota cuál se llevó la mercadería.
Solo el administrador agrega personas: si llega alguien que no está en la lista no se le fía.
**Sin límite de crédito** (decisión del dueño).

`CreditMovement` (`companies/{c}/creditMovements`, plana con `accountId`) es el estado de
cuenta. `amount` con signo: + deuda (SALE, ADVANCE, ADJUSTMENT positivo), − pago (PAYMENT,
PAYROLL_DEDUCTION, ADJUSTMENT negativo). `CreditAccount.balance` es **caché**: todo lo que
escribe o borra un movimiento lo recalcula sumando la colección (`recalculateBalance`),
mismo criterio que `paidAmount` de compras. Nada se edita: los errores se corrigen con un
ajuste, así el estado de cuenta entregado sigue diciendo lo mismo. El saldo que traían del
cuaderno se carga como ajuste "Saldo anterior (cuaderno)".

**Colaboradores por sucursal y "Mi cuenta"** (1 nov 2026, pedido del dueño, sin probar en
dispositivo):
- **En la caja solo salen los colaboradores de la sucursal.** Aplica a fiar, adelanto,
  descuento de colaborador y cobrar crédito, con `creditAccountsForBranch`. La sucursal sale de
  la ficha: `CreditViewModel` arma `employeeBranchByAccountId` al cargar.
- El dueño, o quien tenga `VIEW_ALL_BRANCHES`, ve a todos. Clientes e instituciones salen
  siempre.
- **26 nov 2026: lo que debe un colaborador lo ve SOLO el dueño (OWNER) y él mismo**
  (`seesEmployeeBalances`), aunque la encargada tenga `MANAGE_CREDIT_ACCOUNTS`: caja (fiar, adelanto
  —ya no dice "Ya debe"—, descuento, y la lista de "Cobrar crédito"; al escoger a la persona sí se ve
  lo que debe, para cobrarle), acceso directo "Apuntar a colaborador", pestaña Colaboradores de
  Créditos (escondida), antigüedad y "Cuentas del equipo" (solo dueño). Mismo día: se quitaron
  `MANAGE_EMPLOYEES` y `VIEW_EMPLOYEE_*` a todos los que no son dueño
  (`functions/tools/revoke-employee-profile-access.js`); el "Marcar" del Inicio ahora sale en las
  tablets (`isDeviceAccount`) en vez de colgar de `MANAGE_EMPLOYEES`.
- (Antes) **Lo que debe un colaborador lo ve él y quien tenga `MANAGE_CREDIT_ACCOUNTS`**
  (`showsCreditBalance`). En los buscadores de fiar, adelanto y descuento no aparece el "Debe Q"
  de una compañera. En "Cobrar crédito" sí se ve, porque hay que saber cuánto cobrar.
- **"Mi cuenta"** está en el Inicio para todos menos el dueño (`MyCreditAccountScreen`, ruta
  `credit/mine`, sin permiso). Muestra saldo y estado de cuenta de quien entró, en solo lectura.
  `loadMyAccount` saca a la persona del PIN (`operatorEmployeeId`) o de la ficha ligada al
  usuario. Nunca recibe un id de afuera, y la pantalla solo muestra la cuenta si
  `employeeId == myEmployeeId`, porque el ViewModel es compartido.
- **"Cuentas del equipo"** (Inicio, `MANAGE_CREDIT_ACCOUNTS`) abre Créditos en la pestaña
  Colaboradores, solo los que deben (`teamView`).
- El límite: es una restricción de pantalla. Un equipo de sucursal es una sola cuenta de Firebase
  para todas las personas, así que las reglas de Firestore no pueden separar a una de otra.

- **Colaboradores no se capturan**: `CreditViewModel.load` crea la cuenta de cada colaborador
  activo con id fijo `emp_<employeeId>` (`ensureEmployeeAccount`).
- **Vender fiado** (`SalePaymentMethod.CREDIT`, permiso `SELL_ON_CREDIT`): el POS pide cuenta y,
  si es institución, quién se lo lleva. La venta mueve inventario igual; en la sesión suma a
  `totalCreditSales` y NO a `expectedCashNow`. El cargo se escribe después de la venta con
  `saleId`. **Desde 11 nov 2026 también las cuentas del restaurante** (antes se bloqueaba: se
  pensaba que ya venían cobradas, pero desde octubre todas pasan por este cobro). La cuenta se
  recibe con método CREDIT (`CheckoutPayment.creditAccount*` → `collectPendingSale`) y lleva
  **un cargo por venta** (`chargeCredit` en `confirmSale`): uno por cada cuenta del restaurante y
  otro por el pan, cada uno con su `saleId`.
- **Cobro anticipado en ComandaYa** (11 nov 2026): una orden saldada antes de que cocina la termine
  sigue en "Pendiente" allá. El puente (`OrderApp/functions/sabreopanBridge.js`, `isPrepaidSettled`)
  ahora la manda igual, así la cajera la recibe sin esperar a cocina. Al pasar a "Pagado" no se
  reenvía si nada cambió (`syncFingerprint`); si cambió y ya se recibió, entra como adicional.
- **Cobrar crédito en caja** (`COLLECT_CREDIT_PAYMENT`): abono PAYMENT + si es efectivo un
  `CashMovement` DEPOSIT ligado por `sourceCreditMovementId`; queda en "Último cobro".
- **Adelanto desde la gaveta** (`GIVE_EMPLOYEE_ADVANCE`): ADVANCE en la cuenta del colaborador +
  WITHDRAWAL de la caja, validado contra el efectivo recién leído. Los movimientos de caja con
  `sourceCreditMovementId` no se corrigen desde "Movimientos de caja" (`canAct`): se corrigen en
  la cuenta. Los adelantos ya NO se anotan en el historial del colaborador (la opción se quitó;
  los viejos se siguen viendo).
- **Planilla**: el campo "Créditos y adelantos" (`PayrollRecord.advances`) se propone con el
  saldo de la cuenta en planillas nuevas. Al quedar **PAID** escribe un PAYROLL_DEDUCTION con id
  fijo `payroll_<payrollId>` (`syncPayrollCreditDeduction`): corregirla reescribe el mismo
  renglón, volverla a borrador o borrarla lo quita. `savePayroll` ahora devuelve el registro.
- **Faltantes, multas y vales (26 nov 2026, pedido del dueño, sin probar en dispositivo)**: tres
  cargos nuevos de colaborador (`CASH_SHORTAGE`, `FINE`, `VOUCHER`, en
  `CreditMovementType.employeeChargeTypes`). Son cargos como cualquier otro: suben el saldo y la
  planilla los descuenta con "Créditos, vales y multas" (`PayrollRecord.advances`). Permiso nuevo
  `CHARGE_EMPLOYEE_DEBTS` (grupo Créditos); `MANAGE_CREDIT_ACCOUNTS` también puede.
  - **Al cerrar caja con faltante** (`CloseShortageDialog`, después de "Sí, cerrar"; decisión del
    dueño 26 nov): tres salidas y nada más. (1) "Lo va a pagar": vuelve al conteo, sin cerrar, para
    que meta el dinero y vuelva a contar. (2) "Apuntárselo a <quien abrió la caja> y cerrar": todo
    el faltante a `openedByEmployeeId`; no se escoge a otra persona al cerrar. (3) "Dejarlo
    pendiente y cerrar". El cargo se escribe DESPUÉS del cierre: si falla no se deshace el cierre.
  - **Después, desde el detalle de la caja cerrada** (`ShortageChargeStatus`): dice a quién se
    apuntó o, con permiso, "Apuntar a un colaborador" (a quien sea de la sucursal y por el monto
    que sea hasta el faltante: p. ej. otra persona cobró en esa caja). O se deja como faltante.
  - **Un solo camino**: `CashSessionViewModel.writeShortageCharge`, id fijo
    `shortage_<sessionId>` (`cashShortageMovementId`). Si ya existe se respeta: cambiar persona o
    monto = ajuste en la cuenta (no se reescribe el estado de cuenta). La caja sigue registrando
    su diferencia igual; el cargo no la toca.
  - **Acceso directo "Apuntar a colaborador"** (Inicio → Ventas, `EmployeeChargeQuickScreen`,
    ruta `credit/charge`, `CHARGE_EMPLOYEE_DEBTS` o `MANAGE_CREDIT_ACCOUNTS`): lista de colaboradores
    con buscador, toque → mismo diálogo. Es para la encargada, que no entra a la ficha. Solo los de
    sus sucursales (`user.branchIds`; dueño / `VIEW_ALL_BRANCHES` ven a todos); el "Debe Q" solo con
    `MANAGE_CREDIT_ACCOUNTS`.
  - **Multa / vale / faltante a mano**: botón "Apuntar faltante, multa o vale" en la cuenta del
    colaborador (Créditos y pestaña Créditos de su ficha), motivo obligatorio (lo ve en "Mi cuenta").
- Administración (`MANAGE_CREDIT_ACCOUNTS`, módulo "Créditos" en Ventas): cuentas, pagos por
  transferencia, ajustes y adelantos de caja general. La ficha del colaborador tiene la pestaña
  "Créditos" con el mismo `CreditAccountPanel`.
- **Personas autorizadas**: se editan (mismo id) y se eliminan. Eliminarlas es seguro: cada cargo
  guarda `personName` como snapshot.
- **Antigüedad (FIFO)**: `openCharges` aplica cada pago / ajuste negativo al cargo MÁS VIEJO
  (un pago de más queda a favor y se come los cargos siguientes). `recalculateBalance` guarda los
  cargos abiertos en la cuenta (`openChargeDates/Amounts`), así el reporte
  (`CreditAgingReportScreen`, tramos 0–30/31–60/61–90/+90 vía `creditAgingOf`) y el aviso del
  Inicio (`AlertTarget.CREDIT_OVERDUE`, CRITICAL con saldo de +90) leen una sola colección.
  Cuentas con saldo anteriores al cálculo se rehacen una vez al cargar (`recalculate`).
- **Impresión**: `util/CreditDocuments.kt` arma estado de cuenta y reporte (HTML hoja + ESC/POS
  58/80) desde las mismas funciones que la pantalla. `DocumentPrintButton` (en
  `ProductionOrderPrintButton.kt`) es el botón genérico de imprimir; la orden de producción lo usa.
- **Descuento de colaborador al pagar en efectivo**: el % es **del producto**
  (`Product.employeeDiscountPercent`, pestaña Precios — mayormente empacados y reventa) y la
  persona solo tiene **derecho sí/no** (`CreditAccount.cashDiscountEligible`, en su cuenta; una
  versión anterior guardaba `cashDiscountPercent` por persona y se lee como "con derecho"). En el
  cobro con Efectivo aparece "¿Es un colaborador? Descuento de Q X" solo si algún producto del
  carrito lleva %. `POSViewModel.employeeDiscountAmount` → `employeeCashDiscount` suma línea por
  línea (medio centavo sube); el pan de grupo y el restaurante no descuentan. Va a
  `Sale.discount` + `discountAccountId/Label`. Lo fiado, con tarjeta o transferencia: sin descuento.
- **Hasta dónde descontar (nov 2026)**: la pestaña Precios del producto muestra el costo, lo que
  deja a precio normal, y deja teclear el % **o** lo que paga el colaborador en Q (se guarda el %
  con 4 decimales para que el redondeo de caja dé justo ese precio). Avisa en rojo si queda bajo
  costo, dice el máximo sin perder y trae "A costo". No bloquea: el dueño puede decidir perder.
  Costo = presentación de compra predeterminada (reventa, como el POS) o costo estándar congelado
  del mes (o del anterior) vía `PriceListRepository.getStandardUnitCost`. Lógica pura en
  `model/EmployeeDiscount.kt` (`EmployeeDiscountTest`), UI en `EmployeeDiscountSection.kt`.

### Anticipos de clientes (`CustomerDeposit`) — reemplazan el papel de "ya pagó"

El cliente deja un encargo (pan, un pastel, comida del restaurante) con anticipo o pagado
completo, y lo recoge otro día en **cualquier caja o sucursal**. El anticipo es dinero que entra
a una gaveta hoy pero **todavía no es venta** (si cancela, se devuelve):

- **El diálogo de recibir es pantalla completa** (`ReceiveDepositDialog`): un AlertDialog de alto
  fijo dejaba los campos de abajo tapados por el teclado. Encargo **del catálogo** (productos con
  cantidad, `CustomerDepositItem` en arreglos paralelos, total a precio de hoy como referencia) o
  **del restaurante** (texto: los platillos viven en ComandaYa). Entrega con **calendario + reloj**
  → `deliveryAt` (epoch millis), base de los recordatorios; `deliveryDayLabel` la muestra como
  "Hoy 4:30 PM" y los pendientes se ordenan por entrega. Botones "Solo guardar" y "Guardar e
  imprimir" (sin impresora se guarda igual y se reimprime después).
- **En pantalla ancha (≥720dp, tablet horizontal) va en dos columnas que se desplazan por
  separado** (cliente + encargo | entrega + anticipo) y los botones suben a la barra de arriba:
  con el teclado ocupando media pantalla, una columna a lo ancho dejaba ver solo el campo que se
  llenaba. Nombre y teléfono en una línea desde 480dp. Secciones en tarjetas (`FormSection`).
- **No se acepta una entrega pasada** (`depositDeliveryProblem`): el calendario no ofrece días
  anteriores (`SelectableDates`) y hoy a una hora ya pasada se marca en rojo y no deja guardar;
  `receiveDeposit` lo revalida (el diálogo pudo quedar abierto mientras la hora pasaba). La fecha
  se lee "Miércoles 30/09/2026" (`longDateLabel`).
- **Sucursal de retiro** (`pickupBranchId/Name`): por defecto la de la caja; se elige entre las
  sucursales activas con `CAN_SELL`, y un pedido ligado trae la suya. El comprobante dice
  "Anticipo en: X" y "Recoge en: Y" (en negrita), y la lista de pendientes "Dejó en X · recoge
  en Y" cuando difieren. Vacío en anticipos viejos = la misma donde se dejó
  (`effectivePickupBranchName`).
- **Recibir** (menú de la caja abierta → "Anticipo de cliente"): `companies/{c}/customerDeposits`
  con folio correlativo `ANT-0042` asignado en transacción (`counters/customerDeposits`). El
  efectivo entra como `CashMovement` DEPOSIT con `sourceDepositId` — el cuadre de ESA caja lo
  explica — y **no suma a ventas**. Tarjeta/transferencia suman a `CashSession.totalCardReceipts`
  / `totalTransferReceipts` de esa caja (27 nov 2026; mismo trato para el abono de crédito): el
  voucher queda en la gaveta y el dinero llega hoy al banco, así que entran en `expectedCardNow` /
  `expectedTransferNow` (cuadre de vouchers, entrega de turno) y en tesorería y comisión POS
  (`cardMoneyIn`/`transferMoneyIn`), pero no en ventas. Antes no sumaban a nada: el voucher del
  anticipo sobraba al cerrar y nunca llegaba al banco en Tesorería (caso: ANT-0024, Q170, Bombero
  caja 2, 25 nov). Revisión: `functions/tools/inspect-noncash-deposits.js`. Se imprime el comprobante (`util/CustomerDepositPrint.kt`, por
  `DocumentPrinter`): folio grande y "no es factura".
- **Aplicar** (cobro → "Aplicar anticipo de cliente", busca por folio/nombre/teléfono con
  `CustomerDeposit.matches`): la venta se registra por el TOTAL y el anticipo va en el desglose
  como `SalePaymentMethod.CUSTOMER_DEPOSIT`, que `incrementSaleTotals` suma a `totalSales` y a
  nada de la gaveta; hoy solo se cobra el saldo. Se reparte entre las ventas del cobro con
  `planDepositApplication` (restaurante primero, después el pan). Puede ser parcial: el resto
  queda abierto. No se combina con fiado.
- **Orden de escritura**: el anticipo se reserva (`apply`, en transacción contra el saldo recién
  leído) ANTES de escribir ventas; si el cobro se corta, `release` devuelve solo lo que no llegó
  a ninguna venta. `createSale` ahora suma a la caja **por partes** (`effectivePaymentBreakdown`),
  igual que `collectPendingSale`.
- **Devolver** ("Anticipos pendientes" → Devolver): sale en efectivo de la caja abierta, validado
  contra `expectedCashNow` recién leído; `WITHDRAWAL` con `sourceDepositId`. Los movimientos con
  `sourceDepositId` no se corrigen desde "Movimientos de caja".
- **La factura sale al entregar, por el total** de la venta. El comprobante del anticipo no es
  factura.
- Restaurante: el encargo se anota en ComandaYa (la cocina lo necesita), el anticipo en Migando; al
  entregar, la orden llega como cuenta pendiente, se agrega al carrito y se le aplica el anticipo.
  Regla de operación: anotar el folio en la nota de la orden de ComandaYa.
- El ticket de la venta muestra "Anticipo ANT-0042 −Q" y "Pagado hoy". Lógica pura con tests en
  `CustomerDepositTest` y `CustomerDepositPrintTest`.
- **Ligado a un pedido de cliente** (`CustomerDeposit.customerOrderId/Label`): al recibirlo, "Ligar
  a un pedido" prellena cliente, encargo, entrega y el saldo (`acceptsDeposit`, `depositLabel`,
  `depositDescription` en `model/CustomerOrderDeposit.kt`, tests en `CustomerOrderDepositTest`) y
  registra un `CustomerOrderPayment` ADVANCE con `depositId/depositFolio` — el pedido recalcula
  abonado y saldo. Al entregar y aplicarlo en el cobro, `completeOrderOnDelivery` registra el
  saldo pagado hoy como BALANCE (con `saleId`), liga la venta de pan (`linkedCustomerOrderId`) y
  marca el pedido DELIVERED si ya no debe. Devolverlo registra un pago negativo. Todo esto es no
  crítico: si falla, el dinero ya quedó bien y se avisa.
- **El pedido ya no acepta "Anticipo recibido" tecleado**: era el papel en la app, un número sin
  dinero en ninguna gaveta. El formulario conserva lo que el pedido traía y el detalle lista los
  pagos con su folio. `recordPayment` convierte el anticipo escrito a mano de un pedido viejo en
  un pago "anotado a mano" antes del primer pago real (`legacyAdvanceToMigrate`), porque el
  recálculo suma pagos y lo borraría.
- **Cada caja ve solo los anticipos que se recogen en su sucursal** (31 oct 2026, pedido del
  dueño: la lista mostraba a todos los clientes de la empresa). `depositsForBranch` en
  `DepositDialogs.kt`, con `CustomerDeposit.picksUpAt` (sin sucursal de retiro = donde se dejó):
  "Anticipos pendientes" y "Aplicar anticipo" muestran solo los de aquí; **al buscar** salen
  también los de otras sucursales, después — el cliente que cambió de idea y vino a otra todavía
  se puede atender.
- **"Entregar" llena el carrito con el encargo** (1 nov 2026, sin probar en dispositivo). Lo
  pidieron las encargadas: un anticipo que lo pagaba todo no bajaba el inventario. El cobro sí
  descontaba, pero había que volver a marcar el pan a mano y, "como ya está pagado", se entregaba
  sin pasar por la caja. Caso real: ANT-0003, 200 pirujos en Bombero, abierto y sin ninguna venta.
  También se vio ANT-0004 aplicado por Q12 a la compra de otro cliente. El botón está en
  "Anticipos pendientes", en las tarjetas de los recordatorios (`PickupReminder.canDeliver/depositId`)
  y en el aviso de encargos atrasados al cerrar caja.
  - `POSViewModel.deliverDeposit` vuelve a leer el anticipo: si otra caja ya lo entregó, lo dice.
  - Pide el carrito vacío y que no sea venta de revendedor. Necesita internet, igual que aplicar
    un anticipo.
  - Arma una línea por producto (`CustomerDeposit.deliverableItems`, que suma los repetidos) al
    **precio que se le dijo al cliente** (`SaleLinePriceSource.DEPOSIT_AGREED`; sin precio, el de
    hoy).
  - Deja `deliveringDeposit` en el estado, y el cobro abre con ese anticipo aplicado
    (`PaymentDialog.initialDeposit`). Si el encargo vale más que el anticipo, se cobra la
    diferencia.
  - La cajera puede ajustar cantidades antes de cobrar. Un encargo en texto (restaurante,
    anticipos viejos) no tiene botón: se marca a mano.
- **"Pagado completo" (cancelado) vs "Deja anticipo"** (27 nov 2026, pedido de las encargadas,
  sin probar en dispositivo). Al recibir se elige primero cuál es (`CustomerDeposit.paidInFull`).
  Pagado completo con productos del catálogo: el monto ES el total del encargo y no se teclea
  (no queda saldo de un centavo al entregar); restaurante o pedido sin productos: "Total pagado"
  tecleado. El dinero se trata igual que un anticipo (misma colección, mismo cobro); cambia el
  comprobante ("ENCARGO PAGADO"), el chip "Pagado" en las listas y el aviso.
- **Al entregar se pregunta "¿Se lleva solo esto?"** (`DeliveryScopeDialog`, `askDeliveryScope`):
  muestra el encargo y lo pagado. "Sí, entregar" (o "Sí, cobrar Q saldo") abre el cobro con el
  anticipo aplicado —cubierto, el botón dice "Entregar (pagado con anticipo)" y la venta sale
  del inventario—. "Va a llevar más" deja el carrito para agregar: lo pagado se descuenta como
  anticipo y se cobra la diferencia. "Cancelar" vacía el carrito.
- **Cuadre de lo pagado contra lo que se lleva** (27 nov 2026, sin probar en dispositivo):
  - **"Entregar" también en anticipos en texto** (sin productos del catálogo, o restaurante): deja
    el anticipo elegido con el carrito vacío y la cajera marca lo que se lleva; el cobro abre con
    él aplicado. `PickupReminder.canDeliver` ya es siempre true.
  - **Franja "Entregando ANT-… · cliente"** (`DeliveringDepositBanner`) arriba de la caja mientras
    hay encargo elegido, con "Quitar" (`stopDeliveringDeposit`). Quitar la última línea del carrito
    ya no suelta el encargo: la franja lo muestra, y así no se aplica a la compra del que sigue.
  - **Pagado que no alcanza**: si el anticipo es `paidInFull` y la venta vale más, el cobro
    muestra en naranja "Dejó pagado Q X, pero lo que se lleva vale Q Y: se cobran Q Z".
  - **Sobrante**: si la venta vale menos que el saldo del anticipo, el cobro no se confirma hasta
    elegir "Devolver Q … en efectivo" o "Dejar a favor". Devolver va por `refundDeposit` después de
    la venta (ahora relee el saldo: devuelve solo el resto); si no alcanza el efectivo de la
    gaveta, avisa y queda a favor. Antes el sobrante quedaba abierto sin que nadie lo viera.

- **Editar un anticipo y "Solo descripción"** (16 dic 2026, sin probar en dispositivo). Las cajeras
  anotaban combos de tamales como "Del restaurante" porque era la única forma de escribir texto
  (27 de 31 abiertos). Ahora el encargo tiene tres formas (`DepositWhat`): Del catálogo, Solo
  descripción, Del restaurante; el texto suelto guarda `isRestaurant = false`.
  - "Anticipos pendientes" → **Editar** abre el mismo formulario (`ReceiveDepositDialog.editing`).
    Cambia cliente, productos, descripción, entrega y sucursal. **No cambia monto, método ni caja**:
    ese dinero ya está en un cuadre. Muestra cuánto paga al recoger o cuánto queda a favor.
  - `CustomerDepositRepository.edit` corre en transacción sobre el documento recién leído; rechaza
    lo entregado o devuelto. `CustomerDeposit.edited` (puro) guarda `editedAt/editedByUserName` y
    `originalDescription` (lo primero que se anotó, visible al pasar a productos). Si el encargo
    ahora vale más que lo dejado, `paidInFull` pasa a false.
  - Precios: sin tocar productos quedan los que tenía; al tocarlos se recalculan los combos desde
    el precio normal (`depositItemsForEdit`). Ligado a un pedido no se edita aquí, sino en el pedido.
  - La cantidad del encargo se teclea y el buscador va por palabras sin tildes.
  - Los paches del encargo entran al pedido de la sucursal: ver `produccion.md`, "Encargos de
    clientes en el pedido de paches".

### Recordatorios de la caja: encargos y traslados (31 oct 2026, función desplegada 1 nov, sin probar en dispositivo)

Pedido del dueño: que todas las cajas de la sucursal recuerden los encargos que se entregan ahí
(con o sin anticipo) y los traslados que llegaron y nadie ha recibido.

- **Franja fija sobre el catálogo** (`PosRemindersStrip`), en las dos disposiciones, solo si hay
  algo: "Traslado de Calvario por recibir · Encargos: 1 atrasado · 3 hoy · 1 mañana". Rojo pálido
  si hay algo atrasado, naranja si hay algo de hoy o un traslado, beige si solo de otros días. Un
  toque abre la lista (`PosRemindersListDialog`) con el botón **Recibir** que abre el detalle del
  traslado — o "Avísale a la encargada" si la cuenta no puede recibir (`User.canReceive`).
- **En vivo** (`PosRemindersViewModel`, compartido en `AppViewModels`): `observeOpen` de anticipos,
  `observeForDeliveryBranch` de pedidos y `observeIncoming` de traslados (consulta por destino, no
  la colección entera), más un reloj de 30 s que mueve la urgencia sin cambios en Firestore. Lo
  que otra caja recibe o entrega desaparece en todas. Se deja de escuchar al salir de la caja.
- **Qué entra** (`buildPickupReminders`, `model/PosReminders.kt`): anticipos abiertos que se
  recogen aquí + pedidos activos (no revendedor, de hace ≤7 días) que se entregan desde aquí y
  **no tienen un anticipo abierto** (el que lo tiene sale una vez, con su folio). La hora del
  pedido es texto libre: `parseDeliveryTime` entiende "10:00", "4:30 PM", "10 am"; si no se
  entiende, el pedido es "de hoy" todo el día y no tiene aviso de la hora.
- **Cuándo interrumpe** (un aviso a la vez, nunca encima del cobro ni de la venta exitosa):
  - **Al abrir la caja**, una vez por turno y día: los encargos de hoy/atrasados y los traslados.
  - **Después de una venta** (al cerrar la venta exitosa, que es cuando el cliente ya se fue):
    primero el traslado — si llegó uno nuevo o pasaron **30 min** desde el último aviso
    (`transferNagDue`); "Más tarde" reinicia la cuenta. Si no, "recogen en la próxima hora", una
    vez por encargo. Cuándo se avisó vive en memoria del aparato: es de la cajera de esa caja.
  - **Al cerrar caja** con encargos que ya pasaron de hora: aviso con "Cerrar de todos modos",
    no bloquea (el cliente puede venir mañana, y bloquear invita a "entregarlo" sin entregarlo).
- **A los 2 días sin recibir, aviso al dueño** desde el servidor (`functions/transferReminders.js`,
  cada hora; lógica en `transferOverdue.js` con pruebas): notificación a la sucursal destino
  con permiso `VIEW_CASH_AUDIT` hacia el detalle del traslado. Una sola vez: marca
  `overdueNotifiedAt` en el traslado, en transacción. Lo hace el servidor porque tiene que pasar
  aunque ninguna tablet esté abierta. Los 2 días cuentan desde cuando lo tenían que recibir:
  el día pedido (`forDate`) o el envío, el que sea más tarde. Hasta el 20 nov 2026 eran 2 horas
  desde el envío; el dueño lo subió porque llegaban demasiados avisos de traslados que sí se
  recibían, solo tarde.

### Venta a revendedor (oct 2026)

Paso 2 de `arquitectura/propuesta-rentabilidad-por-sucursal.md`. Los revendedores compran en las
tiendas (no en la planta), casi siempre de contado, a un precio menor que el público pero mayor
que el de las sucursales. Antes la caja solo cobraba `salePrice`: no había forma de cobrarles bien.

- **Un modo de la caja, no una pantalla aparte.** "Venta a revendedor" (menú ⋮ en teléfono,
  "Revendedor" en tablet) elige al cliente (`ExternalCustomer` tipo RESELLER, activo y aprobado) y
  `POSUiState.resellerSale` guarda sus precios ya resueltos para todo el catálogo. Fichas, grupo,
  diálogo de cantidad y carrito muestran ESE precio. Un aviso naranja fijo arriba del catálogo lo
  recuerda y tiene "Volver a mostrador".
- **Misma cascada que el pedido del revendedor**: `domain/ListPriceResolution.kt::resolveListPrices`
  (precio fijo del producto en la lista → porcentaje de la lista × `salePrice` → sin precio),
  redondeado a centavos. `ResellerViewModel` la usa también: lo que ve en su pedido es lo que paga.
- **Sin precio no se cobra.** Un producto sin precio en la lista no entra al carrito (avisa que hay
  que agregarlo en Listas de precios): caer al precio público cobraría de más. Si el revendedor no
  tiene lista asignada, no se entra al modo.
- **Grupo "Pan Q0.50"**: `groupListPrice` — tiene precio solo si TODOS sus panes (los que de verdad
  entran: `salePrice == groupUnitPrice`) cuestan lo mismo en la lista; si no, null y se cobran uno
  por uno. Sin miembros, cae al porcentaje de la lista.
- **Entrar con carrito lleno lo re-precia** (`repriceCart`) en vez de obligar a vaciarlo: la cajera
  se entera tarde de que es revendedor. Lo que no tiene precio se saca y se avisa. Salir lo regresa
  al precio público.
- **De contado y sin descuento de colaborador**: el diálogo de cobro no ofrece crédito ni descuento
  y `confirmSale` lo vuelve a validar. Decisión del dueño: fiar a revendedores es raro.
- **La venta guarda** `resellerId/resellerName/resellerPriceListName` (snapshot) y cada línea su
  `priceListId` + `priceSource` (PRODUCT_OVERRIDE / LIST_FACTOR). El ticket lo dice junto al método
  de pago ("Efectivo · Revendedor: X"), igual en la reimpresión.
- **Al cobrar, la caja vuelve sola a mostrador**: quedarse en modo revendedor le cobraría barato al
  siguiente de la fila.
- Tests: `ListPriceResolutionTest`.

### Alta de revendedores sin app (oct 2026)

Antes un revendedor solo existía si se registraba en la app (`ResellerSetupScreen` → aprobar). La
mayoría no tiene la app, así que **Revendedores** (Home, `ResellerApprovalScreen`) ahora tiene
"Agregar revendedor" y un lápiz en cada tarjeta que abren `ExternalCustomerFormScreen`.
- Alta desde aquí = `registrationStatus` ACTIVE y sin `linkedUserId`: entra directo a la caja.
- Para un revendedor el formulario **exige lista de precios** (sin lista la caja no entra al modo
  revendedor) y pide cómo compra: sucursal y hora si retira, referencia si se le entrega.
- La pantalla solo muestra tipo RESELLER; los clientes recurrentes siguen en Pedidos de clientes.
- Inactivar (switch "Activo") lo saca de la caja sin borrar su historial.
- Los 4 de prueba se borraron con `functions/tools/delete-test-resellers.js` (respaldo en JSON);
  sus 5 pedidos de prueba quedan, guardan el nombre como copia.

### Empaques que se cobran: la bolsa (oct 2026)

Muchas panaderías cobran la bolsa plástica y la caja de pastel; otras no. Decisiones con el dueño:

- **No es producto.** Como `Product` entraría a producción, despacho, terminado, listas y al
  conteo de cierre — quedaría siempre como faltante e inflaría "ventas de pan". Es un catálogo
  aparte, `PackagingItem` (`companies/{c}/packagingItems`: nombre, `salePrice`, `active`,
  `sortOrder`), administrado en Inicio → **Empaques** (`PackagingAdminScreen`, permiso
  `MANAGE_POS_CONFIG`, que también exige la regla de Firestore).
- **Sin inventario.** La compra de bolsas entra como compra rápida (gasto); la venta no descuenta
  nada. Decisión del dueño: por ahora no vale la pena llevar existencia.
- **Un solo precio** para todas las sucursales, y también al revendedor (`repriceCart` deja la
  línea tal cual: la bolsa no está en ninguna lista de precios).
- **Opcional por empresa**: sin empaques activos el POS no muestra nada.
- **POS**: `PackagingQuickBar` ("+ Bolsa Q0.25", con "×2" si ya va) junto al total en
  `CartPanel` (tablet y hoja del carrito) y, en teléfono, sobre la barra azul cuando el carrito
  no está vacío. Va al pie y no en la cuadrícula porque la bolsa se pide al empacar. Cada toque
  suma uno sobre la línea `pkg_<id>`; se quita con el "−" del renglón. Los empaques se observan
  en vivo: un precio nuevo llega a las cajas abiertas sin recargar; lo que ya está en un carrito
  conserva su precio.
- **La venta guarda si se cobró**: línea con `productId = null` + `packagingItemId`
  (`priceSource = PACKAGING`, `stockDeducted = false`) y el encabezado denormaliza
  `packagingUnits`/`packagingAmount`, así el historial lo muestra sin abrir líneas: chip
  "Empaque ×N" en cada venta y filtro Todas / Con empaque / Sin empaque (solo si ese día se cobró
  alguno; "sin empaque" ignora el restaurante). Ticket y FEL lo llevan solos como un renglón más.
- **Reportes**: en el resumen diario entra con clave `pkg_<id>` (`packagingSaleKey`) y NO suma a
  `unitsSold`. `salesSummaryFromDaily` lo saca de `topProducts`/`unitsByProduct` a
  `packagingSales` → sección "Empaques cobrados" del reporte de ventas.
- Tests: `PackagingItemTest`; reglas en `rules-tests` ("configuración solo con su permiso").

### Pago dividido: parte tarjeta, parte efectivo (oct 2026)

Antes un cobro era de un solo método. El modelo ya guardaba `Sale.paymentBreakdown` (nació con
las cuentas partidas de ComandaYa) y la caja y la entrega de turno ya sumaban por desglose; faltaba
poder hacerlo desde el cobro.

- **UI** (`PaymentDialog`): el botón "Dividir cuenta" va DENTRO del campo "Le dieron" (con tarjeta o
  transferencia elegida, debajo del aviso). En una fila propia empujaba el vuelto fuera de la vista
  y había que desplazarse. Se teclea solo lo de **Tarjeta** y **Transferencia** (lado a lado);
  **el efectivo es lo que falta** (`splitPaymentParts`) y va en la etiqueta "Le dieron (efectivo
  Q X)", con el mismo bloque de siempre (montos rápidos, billetes, vuelto) contra ESA parte. El
  vuelto sale solo del efectivo.
- **Decisiones del dueño**: sin fiado combinado (el cargo a la cuenta y la venta tendrían que
  partirse) y sin descuento de colaborador (premia pagar todo de contado; entrar al modo lo quita).
- **Lógica pura** en `model/SplitPayment.kt` (tests `SplitPaymentTest`), en centavos enteros:
  `splitPaymentProblem` (no negativos, que no pase del total), `splitPaymentParts`,
  `allocatePaymentParts` (reparte las partes entre las ventas del cobro —restaurante primero, el
  pan al final, como el anticipo— llenando cada venta en orden tarjeta → transferencia →
  efectivo) y `headerMethodFor`.
- **La venta**: `paymentMethod = MIXED` ("Mixto") solo si ESA venta quedó con más de un método;
  el detalle va en `paymentBreakdown` (+ anticipo si hubo). Las cuentas del restaurante reciben su
  parte por `CheckoutPayment.parts`. `tenderedAmount`/`changeAmount` = de la parte en efectivo.
  `confirmSale(split = …)` revalida todo contra el total recién calculado. Si una sola parte cubre
  el total (tarjeta por todo), se guarda como cobro normal de ese método.
- **Ticket y detalle**: "Mixto · Tarjeta Q 50.00 · Efectivo Q 30.00" (`paymentPartsLabel`).
  "Último cobro" suma las partes de todas las ventas del cobro (`CheckoutRecord.parts`).
- **Reportes**: `SaleContribution.paymentParts` — el resumen diario suma "por método" según el
  desglose (si cuadra con el total y tiene más de una parte); un ticket dividido cuenta como ticket
  en cada método. Esto también corrige las cuentas partidas de ComandaYa, que antes iban enteras a
  un método; el histórico se repara con `rebuildDailyRollups`. Efecto colateral aceptado: una venta
  con anticipo + saldo ahora muestra la parte "Anticipo" en "por método".

#### Varios pagos de cualquier método (nov 2026)

Antes solo había un campo de Tarjeta y uno de Transferencia, más el efectivo como resto: no se
podían dos tarjetas, dos personas en efectivo, ni transferencia + tarjeta sin efectivo.

- **UI**: una lista de pagos (`SplitPartCard`), cada uno con su método (Efectivo / Tarjeta /
  Transferencia) y su monto; **el último no se teclea, es "lo que falta"** (`resolveSplitParts`),
  así se sigue sin cuadrar sumas a mano. "Agregar otro pago" mete el nuevo ANTES del último (hasta
  6). Cada pago en efectivo tiene su "Le dieron" OBLIGATORIO (botón "Justo" lo llena; vacío no cobra — al principio vacío contaba como justo y un pago se daba por cobrado sin anotarlo) y su vuelto; abajo, el vuelto de
  todo el efectivo junto. Los billetes no se llevan por pago en un dividido (no se inventan).
- **Tarjeta**: cada pago con tarjeta es un voucher aparte, así que el mínimo y el recargo van
  **por tarjeta** (`splitCardMinimumProblem`, `splitCardSurcharge`), como los cobra la terminal.
- **La venta no cambia**: los pagos se suman por método (`splitPartsByMethod`) en
  `paymentBreakdown`; dos tarjetas = una parte "Tarjeta" por la suma. Cuadre de vouchers, reportes
  y tesorería siguen igual. Si todos los pagos son del mismo método (dos tarjetas, dos en efectivo)
  la venta queda como cobro normal de ese método, no "Mixto".
- **Transferencia**: una sola cuenta de banco por cobro (`Sale.transferAccountId`); dos
  transferencias del mismo cobro se asumen a la misma cuenta.
- `confirmSale(split = List<PaymentPart>)` vuelve a calcular el último pago contra el total recién
  calculado y revalida todo.

### Pago con tarjeta: mínimo y recargo (oct 2026)

Configurable al 100% por empresa (todas las sucursales): Inicio → **Pago con tarjeta**
(`CardRulesScreen`, permiso `MANAGE_POS_CONFIG`, también en la regla de Firestore). Documento
`companies/{c}/paymentRules/card` (`CardPaymentRules`); sin documento = sin mínimo ni recargo.

- **Mínimo con tarjeta** (`minimumAmount`, 0 = sin mínimo) y **recargo** `NEVER` / `ALWAYS` /
  `BELOW` (solo si es MENOS de `surchargeThreshold`), en `PERCENT` o `FIXED`. La pantalla muestra
  ejemplos ("Venta de Q 30.00 → Q 31.50 (+Q 1.50)") con la regla tal como está escrita.
- **Se compara contra lo que pasa por la terminal**: con Tarjeta, el total (después del
  anticipo); en un pago dividido, solo lo tecleado en Tarjeta. La comisión del banco es sobre eso,
  y dividir la cuenta no esquiva el recargo. Solo tarjeta: la transferencia no paga comisión.
- **La cajera no lo puede quitar** (decisión del dueño): `PaymentDialog` lo suma solo y lo
  muestra en el encabezado ("Recargo tarjeta +Q 1.50") y en el aviso ("Pasá Q 31.50 en la
  terminal"). Debajo del mínimo no deja confirmar ("Tarjeta desde Q 20.00: cobrá en efectivo o
  dividí la cuenta"). `confirmSale` recalcula todo con la regla vigente (observada en vivo).
- **En la venta**: renglón `SaleLine.cardSurcharge = true` (`CARD_SURCHARGE_LINE_NAME`) en la
  venta de pan; si el cobro era solo de cuentas del restaurante, la venta de pan nace con ese único
  renglón. Encabezado `cardSurcharge` + `cardSurchargeRule` (copia de la regla aplicada). La parte
  de tarjeta del desglose lleva el recargo encima.
- **Ticket sí, factura no** (decisión del dueño): sin factura, el ticket lleva el renglón
  "Recargo por pago con tarjeta". Con factura, el recargo NO se describe: se reparte entre los
  productos de la misma venta (`absorberRecargo` en `functions/fel/nucXmlBuilder.js`, y la misma
  regla en `model/CardPaymentRules.kt::absorbSurcharge` para el ticket facturado y su
  reimpresión). La factura tiene que sumar lo cobrado: cada renglón sube centavos enteros POR
  UNIDAD (el servidor redondea el precio unitario al centavo); el sobrante va a un renglón de una
  unidad o se separa una unidad del renglón más grande; sin cantidades enteras queda "Cargo
  adicional". Tests espejo en `CardPaymentRulesTest` y `nucXmlBuilder.test.js`.
- **Reportes**: clave `srg_card`, fuera de top productos y de unidades; `cardSurchargeTotal` →
  sección "Recargo por tarjeta" del reporte de ventas.

### PedidosYa como método de pago (oct 2026)

- `SalePaymentMethod.PEDIDOS_YA`: el pedido lo cobra la app (o su repartidor) y PedidosYa lo
  liquida después. No entra dinero a la gaveta → no suma a `expectedCashNow`.
- Solo en el cobro del POS (`SalePaymentMethod.checkout`); `all` (abonos de crédito, anticipos)
  NO lo incluye. No se divide (`canSplit` falso) ni lleva recargo de tarjeta.
- Caja: `CashSession.totalPedidosYaSales` (sumado en `incrementSaleTotals`), renglón "sin dinero
  en gaveta" en el cierre, en el detalle y en el cierre del día (`DailyCashClose.totalPedidosYaSales`).
  **No pasa de turno** en `ShiftHandover`: no hay voucher físico; el total del día sale de sumar turnos.
- Anular: entra en `SalePaymentMethod.nonCashSettled` → `voidBankAmount` (se devuelve por PedidosYa).
- Reportes: `paymentTotal` de `salesDaily` va por clave de método, así que aparece solo en
  "por método de pago". Montos brutos: la comisión de PedidosYa no se registra.
- Las cuentas del restaurante que llegan de ComandaYa siguen normalizadas a CASH|CARD|TRANSFER.

### Cuentas en espera (oct 2026)

El cliente va por más pan a mitad del cobro: la cajera guarda el carrito, atiende al siguiente y
lo retoma después. `HeldCart` en `companies/{c}/heldCarts` (renglones en arreglos paralelos),
ligado al turno (`sessionId`). Decisiones del dueño: **de cada caja**, descartar **solo se
registra** (no pide permiso) y **no se cierra el turno con cuentas en espera**.

- **Poner en espera**: botón "En espera" junto a "Cobrar" en el carrito (en teléfono, ícono de
  pausa en la barra azul). Nombre opcional ("Señora de rojo"); vacío = "Cuenta N"
  (`nextHeldCartLabel`). Guarda también el modo revendedor. Máximo `MAX_HELD_CARTS` = 5.
- **Fila "En espera"** arriba del catálogo (`HeldCartsBar`): nombre, total y minutos. Un toque
  retoma; si hay otro carrito a medias, ése pasa a espera (**intercambio**, nunca se borra nada).
  Orden en `resumeHeldCart`: guardar el carrito actual → borrar la que se retoma → ponerla en el
  carrito; así nunca queda en las dos partes (se podría cobrar dos veces). Las cuentas del
  restaurante que otra caja recibió mientras tanto se quitan al retomar. Si era revendedor, vuelve
  a ese modo (`startResellerSale`, que re-precia).
- **No toca inventario**: el stock se mueve al cobrar, como siempre.
- **Descartar** (✕ en la ficha, con confirmación): primero `CashAuditEventType.HELD_CART_DISCARDED`
  en la bitácora (monto en `expectedCash`, renglones en `notes`) y después se borra. Es el control
  contra cobrar en efectivo, dejar la cuenta en espera y descartarla.
- **Cierre**: el POS no navega al cierre con cuentas en espera (`CloseBlockedByHeldDialog`) y
  `CashSessionViewModel.closeSession` lo revalida contra Firestore. El cierre automático de cajas
  olvidadas no las toca: quedan huérfanas de un turno cerrado y ya no se ven.
- Tests: `HeldCartTest`; reglas: la cajera las guarda y borra (colección genérica, sin cambio).

## Ventas de esta caja + historial por cobro (oct 2026)

**Problema:** el cliente pide su factura después de cobrar y había que buscar la venta entre las
de toda la sucursal (todas las cajas mezcladas), y el pan y la cuenta del restaurante pagados
juntos salían como dos ventas separadas.

- **`model/SaleOrder.kt`**: `ordersFromSales` agrupa por `checkoutId` (sin él: `sale_<id>`), pan
  primero y restaurante después; excluye `PENDING_COLLECTION`. `uninvoicedSales` = lo que todavía
  se puede facturar (la cuenta que ComandaYa facturó trae `EXTERNA` y queda fuera).
  `matches(query)`: números = monto (prefijo de `35.00`, del cobro o de una de sus ventas) o
  número de orden; letras = mesa, cajero, revendedor, receptor.
- **Historial (`SaleHistoryListScreen`) lista cobros**, con chips de caja, búsqueda y filtro
  Todas / Sin factura / Con factura. Con `posBranchId/posRegisterId` es "Ventas de la caja":
  sucursal fija, "Esta caja" marcada, "Toda la sucursal" amplía. Ruta `pos/sales/{b}/{r}`,
  permiso `OPERATE_POS` o `VIEW_SALES`. Montos por cobro visibles para quien opera la caja; los
  totales del día siguen siendo solo de `VIEW_SALES_VALUE`.
- **`SaleOrderDetailScreen`** (ruta `salesOrder/{key}`): el cobro sale de la lista en vivo
  (`state.sales`), las líneas se cargan por venta. "Facturar este cobro" llama
  `certifySales(uninvoicedIds)` = una factura para pan + restaurante (el servidor exige misma
  sucursal; ya lo cumple porque ComandaYa entra en la sucursal de la caja). Anular/reemitir usan
  la venta con factura: el servidor junta las demás de la factura anterior. Reimprimir arma un
  ticket con el restaurante en un renglón, como el del cobro.
- El VM del historial es compartido: `load()` (Home) limpia caja/filtros; `openForRegister` los
  fija. La pantalla usa un `rememberSaveable initialized` para no resetear al volver del detalle.
- **Encabezado de la caja**: a la vista restaurante (si hay cuentas), lupa, carrito (teléfono),
  último cobro, anotar gasto y ⋮. Todo lo demás en el menú, igual en teléfono y tablet.
- `SaleDetailScreen` (una venta) queda para los enlaces viejos.


### Anular venta / devolución (oct 2026, sin probar en dispositivo)

El cliente devuelve el pan o la cajera se equivocó. El robo que esto puede tapar: el cliente paga
en efectivo, se va, la cajera anula y se queda el dinero — la caja cuadra. Decidido con el dueño:
**sin PIN de autorizador**, pero **motivo obligatorio**, **push al dueño** en cada anulación
(`NotificationType.SALE_VOIDED`, permiso `VIEW_CASH_AUDIT`, tap → bitácora), evento `SALE_VOID` en
la bitácora de cajas y **lista de anuladas en el cuadre**. Lo que disuade es que se vea.

- Desde el detalle del cobro (`SaleOrderDetailScreen` → "Anular venta (devolución)"), permiso
  `VOID_SALE` (el mismo de corregir factura; en un equipo de sucursal lo necesitan la cuenta Y el
  colaborador). Diálogo `VoidSaleDialog` en `pos/SaleVoidUi.kt`.
- **Se anula el cobro entero**, nunca una parte: devolución parcial = anular y volver a cobrar.
  Encaja con FEL (con CF no hay NCRE; se anula y se emite otra).
- **Solo con la caja del cobro abierta** (`saleVoidBlocker` en `model/SaleVoid.kt`, tests en
  `SaleVoidTest`). También bloquea, por ahora: restaurante/ComandaYa, crédito, anticipo, encargo,
  factura todavía emitiéndose o en conflicto.
- **Orden** (`SaleHistoryViewModel.voidOrder`): 1) factura CERTIFICADA → `felRepository.voidInvoice`
  (si falla, nada se tocó); 2) `SaleRepository.voidSale` por venta: transacción con guarda
  COMPLETED → VOIDED, **escritura parcial** (el servidor de FEL guarda campos que la app no
  modela: un `set()` los borraría); devuelve inventario (`DEVOLUCION`/`SALE_VOID` al costo de
  salida `costAtSale`, insumos por `updateBranchStock`); `applySaleVoid` en la caja; resta del
  resumen diario (`SalesDaily - contribution`); 3) bitácora + push (fallas contenidas).
- **Caja** (`CashSession.withSaleVoided`): el efectivo baja de `totalCashSales` (sale de la gaveta,
  el esperado baja igual). **Tarjeta/transferencia NO baja** de su total: el voucher sigue en la
  gaveta y pasa de turno igual; se devuelve **por banco** y queda pendiente en la venta
  (`bankRefundAmount`, "Ya se devolvió por banco" → `bankRefundDoneAt`). `totalSales` y
  `saleCount` bajan; `voidedSaleCount/totalVoidedSales/totalVoidedNonCash` para el cuadre.
- Pan por grupo de precio: no hay stock que devolver; el conteo de cierre ya ignora VOIDED
  (`countsAsRevenue`) y el pan devuelto está en el estante.
- Historial: filtro "Anuladas" y chip "Devolver por banco".

### Cuenta del restaurante: "Cobrar ahora" pasa por el diálogo de pago (27 oct 2026)

"Cobrar ahora" de una cuenta de ComandaYa en efectivo la recibía directo con el efectivo que
ComandaYa pone por omisión, sin preguntar el método: una cuenta pagada con tarjeta en el mostrador
sumaba como efectivo. Ahora (`POSViewModel.chargePendingNow`) la pone sola en el carrito y abre el
diálogo de pago, igual que "Agregar al carrito" + Cobrar. Con otra venta en el carrito no se mezcla
(avisa: cobrarla o ponerla en espera). Si se cancela el pago, la cuenta queda en el carrito.
Decisión del dueño: **todas** las cuentas pasan por el cobro, también las que ComandaYa trae con
tarjeta/transferencia (el mesero se puede equivocar de método); ya se pueden sumar al carrito. Con
solo cuentas del restaurante en el carrito, el diálogo abre con el método que marcó ComandaYa
(`PaymentDialog.initialMethod`); con pan, en efectivo. "Recibir" directo ya no se usa desde la hoja.

### Cambiar forma de pago (26 oct 2026, sin probar en dispositivo)

Primer día en Democracia: un cobro con tarjeta quedó como efectivo y la caja salió con faltante de
efectivo y sobrante de vouchers por lo mismo. Ahora el detalle del cobro (historial y "Ventas de la
caja") tiene **"Cambiar forma de pago"** (`model/SalePaymentChange.kt`, tests `SalePaymentChangeTest`).

- Se corrige el **cobro entero a UN método** (efectivo, tarjeta, transferencia, PedidosYa); un pago
  dividido mal registrado se pasa entero. El total no cambia; la factura tampoco.
- Bloquea (`paymentChangeBlocker`): anulado, crédito, anticipo, caja no encontrada y **caja cerrada que
  se entregó a otro turno** (los vouchers ya pasaron al siguiente). Caja cerrada como cierre del día sí
  se corrige: además de los totales mueve `expectedCash`, `difference`, `expectedCardVouchers` y
  `carriedOutCard/Transfer` (lo contado no cambia).
- Permiso (`paymentChangePermission`): caja abierta `VOID_SALE`; cerrada `VIEW_CASH_AUDIT`.
- `SaleRepository.changePaymentMethod`: venta primero en transacción con guarda (reintento = "ya está
  en ese método"), escritura parcial + `originalPaymentMethod`/`paymentChangedAt/ByName`; después
  `CashSessionRepository.applyTotalsDeltas` (sumas en el servidor) y el resumen del día
  (`daily - antes + después`, sin líneas). `saleTotalsDeltas` y la corrección usan el mismo
  `sessionTotalField`. Bitácora `PAYMENT_CHANGE` + push `SALE_PAYMENT_CHANGED` al dueño.
- **Historial**: chips por forma de pago (solo los métodos del día; un pago dividido sale en cada
  uno) y la línea de resumen suma lo que se ve; con método elegido suma solo esa parte de cada
  cobro ("Caja 1 + Tarjeta" = lo que debería haber en vouchers), sin anuladas. Los montos siguen
  ocultos en "Ventas de la caja" (decisión anterior).
- **Color por método** (`ui/theme/PaymentMethodTone.kt`): efectivo verde, tarjeta azul,
  transferencia morado, PedidosYa naranja; chips en la lista, el detalle y los filtros.

## Sacar del mostrador: merma, accidente, regalo (oct 2026)

Con la caja abierta no había cómo dar de baja pan: todo esperaba al conteo de cierre y ahí
cualquier faltante parecía lo mismo. Menú ⋮ del POS → "Sacar del mostrador". Modelo y reglas en
`model/CounterRemoval.kt` (`CounterRemovalTest`), colección `counterRemovals` (historial, no se
borra), repo `FirebaseCounterRemovalRepository`, VM `CounterRemovalViewModel`.

**1 nov 2026: en el menú se llama "Sacar de estantería"** (el nombre "Sacar del mostrador"
no se entendía). Además hay un caso nuevo, **Merma** (`CounterRemovalKind.SPOILED`): pan del
estante que ya está en mal estado y no se puede vender (viejo, duro, con moho). "Venía mal" es
para lo que llegó así de la planta. Los dos son `MERMA` con foto (`requiresPhoto`), pero se
cuentan por separado en el resumen del turno, en la lista y por persona (`spoiledUnits/Cost`).
El módulo del Home se sigue llamando "Salidas del mostrador".

El dueño quiere los tres casos separados, y que la cajera no pueda disfrazar uno de otro. El
sistema no sabe quién tiró el pan: cada caso tiene un control que hace que mentir cueste más:

| Caso | Movimiento | Control |
|---|---|---|
| Merma: ya no se puede vender (`SPOILED`, nov 2026) | `MERMA` (ref `COUNTER_REMOVAL`) | Foto obligatoria |
| Venía mal | `MERMA` (ref `COUNTER_REMOVAL`) | Foto obligatoria |
| Se cayó / se arruinó aquí | `ACCIDENTE` + cargo a costo en la cuenta de la colaboradora (`CreditMovementType.ACCIDENT`, id fijo `accident_<id>`) | Si la responsable no es quien está en la caja, confirma con SU PIN (`verifyPin`). Sin PIN asignado: se registra igual (`responsibleConfirmation = NONE`) y avisa al dueño |
| Lo regalé | `CORTESIA` | Sin PIN; nota obligatoria; cuota diaria en Q a precio de venta por sucursal (`Branch.dailyCourtesyQuota`, solo OWNER la edita en el form de sucursal). **Pasarse bloquea**; 0 = no se regala. La cuota se relee justo antes de guardar |

- **Perdonar** (`FORGIVE_STAFF_ACCIDENT`, sensible): encabezado marcado primero y luego un
  `ADJUSTMENT` negativo con id fijo; el cargo nunca se borra. **Nadie se perdona a sí misma**
  (`accidentForgiveBlocker`); la ficha propia sale de `operatorEmployeeId` o de
  `Employee.userId`. Si la responsable tiene el permiso de perdonar, el accidente avisa al
  dueño para que él decida. Perdonar siempre avisa (`NotificationType.COUNTER_ACCIDENT`).
- **Por qué no rompe el conteo**: la salida baja el stock en el momento, así que el conteo ya
  espera menos y el faltante del pan por grupo queda solo como venta. Lo que NO se registra
  aparece en el conteo como faltante (y en el grupo, como venta sin efectivo).
- **Reportes**: el financiero toma la merma del conteo; lo sacado en caja ya no llega ahí como
  faltante, por eso `StockMovementSummary.counterDamagedValue` y `courtesyValue` (a costo) se
  restan aparte en la utilidad con su propia línea. El accidente no se resta (se cobró).
- Pantalla "Salidas del mostrador" (Home → Ventas; `VIEW_CASH_AUDIT`, `FORGIVE_STAFF_ACCIDENT`
  o `MANAGE_FINISHED_STOCK`): sucursal, Hoy/7/30 días, tipo, foto ampliable, **resumen por
  persona** (`counterRemovalByPerson`: merma y regalo para quien registró, accidente para la
  responsable — ahí se ven los patrones) y "Perdonar".
- El cierre de turno muestra "Salió del mostrador sin venta" (`counterRemovalSummary`).
- Pendiente: el descuento en planilla del cargo lo decide el dueño con su contador (queda como
  deuda en la cuenta, no se descuenta solo).

### A cuenta del administrador (nov 2026)

Producto que se llevan los dueños (Fernando y Sindel). Antes la opción era sacarlo como merma o
regalo (ensucia reportes y cuota) o pagarlo; el dueño se paga sueldo, así que lo que se lleva
debe salir **de su sueldo**, no de la empresa. 5.º caso de "Sacar de estantería"
(`CounterRemovalKind.ADMIN_ACCOUNT`):

- **Lo registra la cajera** en la tablet cuando le entrega el producto al dueño (decisión del
  dueño, 4 nov: que el personal vea que ni el dueño toma producto sin anotarlo). Cualquier caja,
  sin PIN ni nota, y **sin escoger cuál dueño**: es una sola cuenta del administrador.
- Sale **a costo** (`chargeAmount = totalCost`, Kardex `CUENTA_ADMINISTRADOR`); bloquea si no hay
  costo. No mueve la gaveta, no es merma ni regalo (el financiero no lo resta, igual que el accidente).
- **Avisa siempre** (`NotificationType.ADMIN_ACCOUNT_CHARGE`, permiso `MANAGE_TREASURY`, que
  los OWNER tienen implícito): les llega a todos los dueños que haya — nadie saca a nombre de
  ellos sin que se sepa.
- **Tesorería**: saldo = cargos − `TreasuryMovement.adminAccountDeducted` de los sueldos
  (`adminAccountStatus`, se suma al leer, nunca se guarda). "Pagar sueldo" relee los cargos y
  descuenta todo lo pendiente hasta el monto del sueldo (`adminDeductionFor`); lo sacado después
  de pagar queda para el siguiente sueldo. Borrar el pago devuelve lo descontado a pendiente.
- El movimiento y el **gasto del sueldo son el neto** (sueldo − descontado): el producto ya está
  en las compras de insumos/reventa del estado de resultados; con el sueldo completo se restaría
  dos veces. La nota del gasto dice el sueldo completo y lo descontado.
- Pruebas en `AdminAccountTest`.

### Pan de colaborador (oct 2026)

De cortesía, las colaboradoras pueden tomar pan de Q0.50 (y de ningún otro precio). Antes no
quedaba registrado y salía en el conteo de cierre como faltante. En el pan por grupo eso
significa venta sin dinero en la gaveta. Ahora es el 4.º caso de "Sacar del mostrador"
(`CounterRemovalKind.STAFF_BREAD`):

- **Sin escoger el tipo**, igual que la venta del grupo: se anotan unidades del grupo
  (`groupId/groupUnits/groupUnitPrice` en el encabezado, sin líneas) y **no descuenta al
  registrarse**. El conteo de cierre las reparte con `allocateGroupSales(..., staffUnitsByGroup)`
  **después** de la venta, porque la venta es dinero que ya está en la gaveta y va primero.
  Escribe `PAN_COLABORADOR` a costo y `BreadCountLine.staffBread`. La merma queda como faltante −
  vendido − colaborador. Lo que no cabe en el faltante sale como "no explicado".
- **Para quién**: va en `responsibleEmployeeId`, **sin PIN** (decisión del dueño, 28 oct: todas
  tienen derecho y no todas tienen PIN). El control es el tope y el resumen por persona.
- **Tope por persona y día** (`Branch.dailyStaffBreadUnits`, el dueño pidió 4; solo el OWNER lo
  edita en Sucursales). Cuenta lo que la persona ya tomó en **cualquier** sucursal
  (`staffBreadUsedOn`) y **bloquea**. Se relee justo antes de guardar.
- Reportes: "Salidas del mostrador" tiene filtro propio y lo muestra por persona. El financiero
  lo resta en su propia línea, "Pan de colaboradores (a costo)" (`StockMovementSummary.staffBreadValue`).

### Pan en platillos del restaurante (oct 2026)

La cocina toma pan del mostrador para algunos platillos (el chicken sandwich lleva un pirujo con
punta), y el conteo lo veía como faltante. Ahora se configura una vez en Inicio → **Pan en platillos**
(`RestaurantDishBreadScreen`, permiso `MANAGE_POS_CONFIG`, regla de Firestore también) qué pan
lleva cada platillo. La cocina no anota nada.

- `companies/{c}/restaurantDishes/{externalItemId}`: el id es el del platillo en ComandaYa (la
  línea de la cuenta trae `externalItemId`), así que renombrarlo allá no rompe el vínculo. **El
  servidor crea el documento** la primera vez que llega el platillo. La app solo hace `update`
  del pan (`breadProductIds/Names/Quantities`).
- **Se descuenta al llegar la cuenta** (`ingestExternalSale`, decisión del dueño): suma en el
  servidor sobre `finishedStocks` + Kardex `CONSUMO_RESTAURANTE` (ref `RESTAURANT_ORDER`, a
  costo), dentro de la misma transacción de la venta. La venta guarda `appliedBread`. Un reenvío
  corregido aplica solo la diferencia y una cancelación antes de recibirse lo devuelve
  (`restaurantBread.js`, con pruebas). Los adicionales de una cuenta ya recibida descuentan solo
  su pan.
- No va al P&L (igual que la venta: el costo del pan es consumo, no gasto). El conteo ya espera
  ese pan de menos.
- **Pan asignado después (29 oct)**: un platillo nuevo aparece en la pantalla recién al llegar su
  primera cuenta, y esa cuenta no descontaba (pasó con la primera dona de Democracia). El trigger
  `applyDishBreadToToday` (`restaurantDishSync.js`) escucha cambios del pan de un platillo y pone
  al día las cuentas **de hoy** que lo traen: lo ya descontado se lee del **Kardex de la cuenta**
  (`breadFromMovements`, no de `appliedBread`) y aplica solo la diferencia. Días anteriores no se
  tocan. Ignora canceladas y anuladas.
- `collectPendingSale` hacía `set()` de la cuenta entera y borraba `appliedBread`/`appliedRollup`/
  `accountedItems` (campos solo del servidor); ahora es `update()`. Por eso las cuentas recibidas
  antes del 29 oct no tienen `appliedBread`.
- `tools/seed-restaurant-dishes.js` da de alta los platillos que llegaron antes de existir el
  catálogo; `tools/inspect-dish-bread.js` revisa platillos, cuentas y Kardex (solo lectura).
- **Por revisar (10 nov 2026)**. "A veces no descuenta" resultó ser siempre pan asignado días
  después de vender el platillo (12 de 181 cuentas en 10 días; el resto descontó bien). El día
  siguiente no se corrige a propósito: el conteo de esa noche ya lo anotó como faltante. Ahora
  `RestaurantDish.reviewedAt` separa "no lleva pan" de "nadie lo ha visto": guardar (con o sin
  pan) lo marca, los pendientes salen arriba con "No lleva pan" de un toque, y el servidor avisa
  (`RESTAURANT_DISH_NEW`, id fijo `restaurant_dish_{id}`, permiso `MANAGE_POS_CONFIG`) la primera
  vez que llega un platillo, para asignarlo el mismo día.
- **El huevo no va en Pan en platillos**: la pantalla solo ofrece productos con inventario propio
  (`hasOwnFinishedStock`). El huevo de la cocina sale por **Sacar del mostrador → "Sacar para
  restaurante"** (`CounterRemovalKind.RESTAURANT`, por cartón, a costo, sin PIN ni cuota): va en
  muchos platillos y en cantidades que cambian, y el quebrado/empanizado nunca queda en una cuenta.
  Kardex del insumo tipo `CONSUMO_RESTAURANTE` ("Restaurante"); un terminado sale como
  `FinishedMovementType.CONSUMO_RESTAURANTE`, el mismo del pan de los platillos, y no va al P&L.
  La opción se llama **"Para restaurante"** (nov 2026).
- **Pan de grupo en un platillo (nov 2026)**: "Pan pequeño" es cualquier pan de Q0.50. Fijarle un
  pan exacto daba un dato malo (la sheca que se llevó salía "sin cobrar" y el francés sobrando), así
  que en el diálogo se puede escoger **"Cualquier Pan Q0.50"** (`RestaurantDishBread.groupId`,
  guardado en `breadGroupIds/Names/Quantities`). El servidor **no descuenta ningún pan**:
  `groupNeedFor` escribe en el encabezado de la cuenta `restaurantGroupIds/restaurantGroupUnits`
  (reescrito entero en cada envío; cancelada = vacío; el adicional lleva solo sus líneas nuevas), y
  `applyDishBreadToToday` también los pone al día. El conteo de cierre los lee en la misma consulta
  de ventas (`GroupSalesWindow.restaurantUnitsByGroup`) y `allocateGroupSales` los reparte por
  faltante **después de la venta y antes del pan de colaborador** (es una cuenta cobrada; el pan de
  colaborador no es dinero). Movimiento `CONSUMO_RESTAURANTE` a costo con id fijo del conteo,
  `BreadCountLine.restaurantBread`, y en el cuadre del grupo una fila "Platillos del restaurante".
  Tests: `RestaurantGroupBreadTest`, `restaurantBread.test.js`.
- **Degustación / promoción (nov 2026)**: `CounterRemovalKind.TASTING`. Caso: paches pequeños
  (3 de 1 grande) para dar a probar los tamales navideños en todas las sucursales. Se pide como
  pache grande normal (50 grandes = 150 pequeños; masa y relleno escalan igual) y en la tienda se
  saca por aquí. **A costo, sin cuota de regalos**: la cuota vigila a la cajera regalando, y una
  promoción del dueño la ensuciaba (y la bloqueaba: 50 × Q11). Solo con el permiso sensible
  `GIVE_TASTING_SAMPLES` (la opción ni aparece sin él; el VM lo vuelve a revisar) y con nota
  obligatoria. Kardex `FinishedMovementType.DEGUSTACION`; `StockMovementSummary.tastingValue` lo
  resta en el P&L como renglón propio "Degustación / promoción (a costo)". Las reglas no validan
  `kind`, así que no hubo que publicarlas.


---

## Cobro sin internet (oct 2026)

**Problema**: el cobro descontaba inventario con `runTransaction` (falla sin internet) y esperaba el acuse de
cada escritura (sin internet nunca llega: el cobro se quedaba girando). Y aunque se encolara, un
leer-modificar-escribir hecho en el equipo pisa al de otra caja cuando las dos suben tarde.

**Decisión** (aprobada por el dueño): `FirebaseSaleRepository.createSale` arma **un solo `WriteBatch`** que no lee
del servidor:

- venta + líneas (ids fijados antes) + Kardex de terminado (`finishedMovements`) o de insumo (`ingredients/{id}/movements`);
- `finishedStocks.currentStock` / `branchStocks.currentStock` como **suma en el servidor** (`incrementBy(-qty)`, `set(merge)`);
- totales de la sesión (`saleTotalsDeltas` → `toSessionIncrements`, la misma tabla que usa `incrementSaleTotals`);
- resumen del día: `(SalesDaily() + aporte).toIncrementMap()` — la misma fórmula que la reconstrucción, traducida a sumas.

Todo o nada. Firestore lo aplica al instante en el equipo (el inventario del POS baja aunque no haya red), lo
guarda en su cola en disco (Android) y lo sube solo. Se espera el acuse `CONFIRM_WAIT_MS` (4 s): rechazo rápido =
error y la venta no existe; sin acuse = venta "por subir" y el cobro sigue.

- `incrementBy(Double)` (`data/FirestoreIncrement.kt`, expect/actual): GitLive 2.1.0 solo trae `increment(Int)`.
  Android envuelve el `FieldValue` nativo con `decode(FieldValueSerializer, …)` (de ahí la dependencia
  `firebase-common-internal`); JS pasa el número por `increment` (en JS Int y Double son lo mismo).
- `domain/ConnectionStatus` (global): `isOnline` (lo alimenta `ConnectivityBannerHost`), `pendingSales`,
  `failedSales`. La franja de arriba muestra "N venta(s) por subir"/"subiendo…"; un rechazo tardío abre un
  diálogo en cualquier pantalla (la venta se deshizo en el equipo, pero el dinero está en la gaveta).
- Costo (`costAtSale`) y saldo previo del Kardex de insumos salen de `getQuick()`: servidor si contesta en 2 s,
  si no la caché. El `balanceBefore/After` de una venta es **referencia**; el saldo real es la suma de movimientos.
- Lotes FEFO del insumo vendido (`IngredientRepository.consumeLotsForSale`): después de que el paquete sube,
  porque necesitan una consulta.
- **Se puede vender de más**: dos cajas sin internet venden el último pastel → stock −1, explicado por el Kardex.
  Igual en `branchStocks` (antes `updateBranchStock` lo topaba en 0; la venta ya no pasa por ahí).

**Necesita internet (bloqueado con mensaje, `requireOnline`)**: crédito, anticipos (aplicar/recibir/devolver),
cuentas del restaurante, cuentas en espera, abonos, adelantos, porcionar, anular venta/factura, facturar desde
el historial, **cerrar caja** (además exige `pendingSales == 0`). Sin internet la sesión se revalida contra lo
último que trajo su listener.

**Factura sin internet (paso 2)**: sí se puede. No hizo falta cola nueva: la venta ya nace `SOLICITADA` con el
receptor adentro (`fel.md`, fase 3a) y viaja en el mismo batch. Al subir, `felReintentarPendientes` la barre
(cada 5 min, las de más de 2 min) y la certifica con la fecha del momento en que se emite. El POS además la pide
él mismo (`queueOfflineInvoice` → `flushOfflineInvoices`) apenas hay red y `pendingSales == 0`, para no esperar
el barrido; si coinciden, el candado del DTE deja pasar una.
- El acuse dice "Factura pendiente — se emite sola al volver"; el ticket impreso sale sin factura y con el pie
  `OFFLINE_INVOICE_FOOTER` ("Factura electrónica en trámite…"). La factura se reimprime desde el historial.
- La consulta del NIT a la SAT no se intenta sin red (se colgaría): el nombre se escribe a mano. El dígito
  verificador y el límite de CF se validan igual en el equipo.
- Un rechazo al emitir (NIT que no existe, por ejemplo) se avisa en el POS si la caja sigue abierta; si no, queda
  RECHAZADO en el historial para "Facturar de nuevo".
- La fecha de la factura es la de emisión, no la del cobro: una venta de las 23:50 que sube al día siguiente sale
  con fecha del día siguiente.

**Web**: la cola de Firestore vive en memoria (recargar = perder ventas), así que `offlineSalesSupported = false`
en `jsMain/di/PlatformInitializer.kt` y el POS web no cobra sin conexión. Fase 3: caché persistente (IndexedDB)
+ service worker.

**Pendiente**: el contador `pendingSales` vive en memoria (si cierran la app sin red, las ventas suben igual
pero el contador arranca en 0); detectar pendientes de verdad requeriría `hasPendingWrites` en un listener.
iOS: `incrementBy` y `rememberIsOnline` sin compilar/implementar.

## Ofertas por producto (nov 2026)

Porciones de pastel por vencer, pan de muerto que hay que mover, "los martes la concha a Q1.50".
Una `Promotion` (`model/Promotion.kt`, `PromotionTest`) es producto + sucursal + precio fijo o %
+ cantidad límite opcional + fechas + días de la semana y horario opcionales.

- **La caja la aplica sola** (`presentation/pos/PromotionCart.kt::priceCartWithPromotions`,
  `PromotionCartTest`): si la cajera pudiera decidir, cobraría completo, registraría la oferta y
  se quedaría la diferencia. Cada cambio del carrito y cada cambio de las ofertas (listener)
  junta las líneas de un producto y las vuelve a partir: hasta lo que le queda a la oferta en una
  línea `PROMOTION` (con `promotionId` y `listUnitPrice` = el normal), el resto a precio normal.
  La línea "normal" se reconoce por `priceSource`, no por el id (una cuenta en espera retomada
  trae el precio de oferta sin el id). Si hay varias, la de precio más bajo.
- **No aplica**: a revendedor (vuelve a una línea normal y la reprecia su lista), al pan de grupo
  (no se elige en caja; el formulario ni lo ofrece), a la entrega de anticipo (`DEPOSIT_AGREED`).
  No se suma al descuento de colaborador.
- **Contador**: `soldUnits` se SUMA en el servidor dentro del `WriteBatch` del cobro (funciona sin
  internet; dos cajas sin conexión pueden pasarse por una o dos unidades, aceptado). Anular la
  venta lo resta. Con oferta puede haber dos líneas del mismo producto: el cobro suma el saldo de
  terminado una vez por producto y deja un movimiento por línea.
- **Quién**: permiso `MANAGE_PROMOTIONS` (sensible), en su sucursal. Tope 50% salvo el dueño,
  validado en el formulario (`promotionProblem`) y en la regla (`promotionPriceOk` lee el
  `salePrice` del producto). La caja solo puede tocar `soldUnits`; terminar solo cambia
  `active/endedByUserName/endedAt`; nadie borra. Cada oferta nueva avisa a `VIEW_CASH_AUDIT`
  (`PROMOTION_CREATED` → pantalla Ofertas de la sucursal).
- **Factura** (`functions/fel/nucXmlBuilder.js::lineasFacturables`): precio normal con su
  descuento. El descuento de oferta va por unidad y se suma al final: no se resta del descuento
  del encabezado (colaborador) y no se duplica si el recargo de tarjeta parte una línea.
- **Pantalla** Inicio → Ofertas (`PromotionScreen`): activas/programadas/agotadas/terminadas, con
  vendidas, quedan y "se dejó de cobrar". La ficha del POS muestra OFERTA y el normal tachado.


**Huevo y lista completa en "Sacar de estantería" (4 nov 2026).** El diálogo ya no corta a 8 productos: sin buscar muestra todo lo que tiene existencia y buscando muestra cualquier producto. Los productos respaldados por insumo (el huevo) entran: `CounterRemovalLine.linkedIngredientId`/`ingredientUnitsPerSale` (arreglos `lineIngredient*` en el doc) y `register` los baja por `IngredientRepository.updateBranchStock` con Kardex del insumo tipo `SALIDA_MOSTRADOR`, no por el terminado. El costo es `Product.purchaseCost`, como en la venta.

## Combos (dic 2026)

"6 tamales tradicionales + 1 pan de molde por Q80". No es un producto: la cajera marca los sabores
y el pan, y la caja baja sola al precio del combo, así el inventario baja por sabor y el pedido a la
planta no mezcla paches con pan de molde.

- `companies/{c}/saleCombos/{id}` (`model/SaleCombo.kt`): precio, `itemCount` piezas de
  `itemProductIds` + UNA de `companionProductIds`, fechas. Vale para todas las sucursales. Regla:
  escribe `MANAGE_POS_CONFIG`. **Sin pantalla**: se cargan con
  `functions/tools/create-combos-navidenos-2026-12-16.js`.
- `comboShares` escoge la combinación que más ahorra y reparte la rebaja al centavo (el pan absorbe el
  redondeo). `applyCombosToCart` corre siempre DESPUÉS de `priceCartWithPromotions`, que deshace el
  combo anterior; por eso `removeLine` también re-precia. No entra lo que ya tiene oferta, precio de
  encargo, lista de revendedor ni descuento de colaborador.
- La línea queda `priceSource = COMBO` + `comboName`, **sin `promotionId`**: ese campo suma
  `soldUnits` en `promotions` y la regla rechazaría el cobro entero. La factura sale al precio de combo.
- **Encargos**: `ReceiveDepositDialog` cotiza con `applyCombosToDeposit` y guarda el precio de combo
  por renglón; al entregar es `DEPOSIT_AGREED`. `deliverableItems` agrupa por producto **y precio**.
- Tests: `ComboCartTest`.

## Rendimiento del POS (nov 2026)

Reporte: "se pone lento" al abrir Cobrar, al tocar productos, y fotos que tardan. Causas y arreglos:

- **Fotos sin achicar**: se subían tal cual de la cámara. 206 fotos = 386 MB (promedio 1.9 MB, mayor 21 MB), más que el caché de disco de Coil (256 MB): las tablets las botaban y volvían a bajar. Ahora `androidMain/data/ImageCompressor` las deja en 1024 px / JPEG 80 (respeta EXIF) en todos los uploaders de fotos; boletas y facturas a 1800 px / 85 para que se lean. Las viejas se recomprimen con `functions/tools/shrink-product-images.js` (simula por defecto; `--apply` respalda en `backups/products_original/` y cambia solo `imageUrl`).
- **Créditos recargados en cada venta**: `creditViewModel.load` (todas las cuentas + todos los colaboradores) corría al cambiar `notice` y `lastReceiptData`, o sea 2–3 veces por cobro. Ahora solo al entrar y cuando sube `POSUiState.creditVersion` (venta fiada, abono, adelanto).
- **Anticipos pedidos al abrir Cobrar**: ahora se leen en segundo plano al abrir la caja y el cobro reusa la lista de < 2 min (`openDepositsLoadedAt`). Es seguro: `apply` revalida en transacción. Tras usar un anticipo se invalida.
- **Revalidar sesión antes de cobrar**: la lectura al servidor tiene tope de 1.2 s (`SESSION_CHECK_WAIT_MS`); si no contesta vale la del listener.
- **Redibujos**: derivados del carrito/catálogo y los argumentos de `PaymentDialog` van en `remember` (antes cada venta de otra caja creaba objetos nuevos y redibujaba la cuadrícula y el cobro abierto). `CartFlightState.sources/target` son mapas comunes: se escribían en cada cuadro del scroll y nadie los dibuja.
- **Orden de "Todos" que a veces salía alfabético**: `productsToShow` no tenía `popularityByKey` en la clave del `remember` (si las ventas llegaban después que los productos, la lista no se reordenaba) y el orden vivía solo en memoria. Ahora se guarda en `LocalPreferences` (`pos_popularity|empresa|sucursal`), se aplica antes de publicar los productos, y la lectura fresca del día se aplica en la siguiente entrada para no mover fichas mientras se cobra. Es por sucursal (todas sus cajas), no por caja.
- Fotos existentes recomprimidas el 9 nov 2026 (124 fotos, 361 MB → 15 MB).
- **Fondo negro en fotos sin fondo (10 nov 2026)**: el script pasó todo a JPEG, que no tiene transparencia. `fix-transparent-product-images.js` rehízo desde `backups/products_original/` las 95 que tenían píxeles transparentes, como WebP con alfa (misma ruta, token nuevo). `ImageCompressor` ahora usa WebP si el bitmap tiene alfa.
- **Congelado antes del vuelto (10 nov 2026)**: el cobro esperaba la lectura de la sesión al servidor (hasta 1.2 s) y el acuse del paquete (hasta 4 s). Ahora la sesión sale del listener en vivo y el acuse se espera `CONFIRM_WAIT_MS` = 700 ms; un rechazo tardío sale por `ConnectionStatus.failedSales`. Ojo: las reglas NO validan que la caja esté abierta; eso lo cubre solo el listener.
- **Web: fotos a tamaño completo en memoria**: `JsImageCache` guardaba hasta 300 fotos decodificadas al tamaño original (~48 MB c/u de cámara): candidato a la pantalla en blanco en navegador. Ahora se reducen a 512 px al decodificar.
- **Achicar en el servidor (10 nov 2026)**: `functions/productImages.js` (`achicarFotoProducto`, us-east1 como el bucket) achica toda foto que entra a `products/` y pesa > 250 KB, venga de tablets viejas o de la web (que no achica): 1024 px, WebP si tiene transparencia, JPEG si no; misma ruta y mismo token (la URL del producto no cambia), original a `backups/products_original/`, marca `bakeosShrunk` contra el bucle. Solo catálogo: facturas y boletas no pasan por ahí (decisión del dueño).
- **Listeners de toda la empresa (19 nov 2026)** — la causa principal de "la caja se traba" que quedaba. Cada venta de CUALQUIER caja disparaba en TODAS las tablets lecturas de colecciones enteras, deserializadas en el hilo principal:
  - `observeStocksForBranch` escuchaba `finishedStocks` de todas las sucursales (filtraba en memoria) → ahora `where branchId`.
  - `observeOpenSessions` escuchaba todos los turnos de la historia (cada venta sube los totales de su sesión) → `where status == OPEN`.
  - `observePendingCollections` escuchaba todas las ventas del día de la empresa → `status == PENDING_COLLECTION` y `branchId` en el servidor (dos igualdades, sin índice compuesto), fecha en memoria.
  - `observeCloseForDate` y `CashRegister.observeForBranch` → `where branchId`.
  - Los listeners de la caja (`POSViewModel`, `CashSessionViewModel`, `PosRemindersViewModel`) llevan `.offMain()` (`util/FlowThreading.kt`): la conversión de documentos corre en `Dispatchers.Default`. Las existencias se convierten a mapa antes y con `distinctUntilChanged`.
- **Vuelto inmediato (19 nov 2026)**: `CONFIRM_WAIT_MS` = 0 (el paquete ya está aplicado en el equipo; un rechazo sale por `failedSales`) y `commit()` arranca `UNDISPATCHED` para quedar en la cola local antes de devolver. `QUICK_READ_MS` 2 s → 600 ms (solo para un producto sin documento de existencia).
- **Cuadrícula (19 nov 2026)**: el toque de producto es una lambda recordada (`rememberUpdatedState` del carrito) en vez de `::fun` local, que hacía rearmar todas las fichas en cada toque; `ImageRequest` recordado por URL; `CartFlightState` guarda `LayoutCoordinates` y calcula el rectángulo solo al tocar.
- **R8 activado (19 nov 2026)**: `isMinifyEnabled = true` + `composeApp/proguard-rules.pro` (modelos, kotlinx.serialization, GitLive, googleid). Probar la app completa con el release antes de publicar; el mapping va a Play junto con el AAB.

### Restaurante para llevar desde la caja (27 nov 2026, sin desplegar ni probar)

La caja de una sucursal con restaurante toma órdenes de ComandaYa (para llevar) y llegan a cocina
como si las hubiera tomado un mesero. Solo Sabreopan (mismo `config/comandayaIntegration` y misma
clave que el puente; en ComandaYa, id del restaurante literal).

**Decisión del dueño: enviar y luego cobrar.** "Enviar a cocina" crea la orden en ComandaYa y la
cuenta regresa sola por el puente en segundos, como cualquier cuenta del restaurante
(`PENDING_COLLECTION`). La caja la mete sola al carrito y se cobra con **el cobro de siempre**
(pan junto, pago dividido, factura única, cuadre, pan de los platillos, resumen del día). Cero lógica
de dinero nueva. A cambio, mandar a cocina necesita internet. Se descartó cobrar primero y mandar
por buzón, porque obligaba a duplicar en el POS el resumen del día, el pan y el cuadre.

Las piezas:
- **Menú espejo** `companies/{c}/restaurantMenu/current`: un documento, con `dishesJson` y
  `categoriesJson` como texto JSON (GitLive no lee listas de objetos) y `bakeosBranchMap`
  (sucursal Migando → ComandaYa). Solo lo escribe `ingestRestaurantMenu` (la regla lo excluye de
  `canWriteCollection`). En ComandaYa, `syncSabreopanMenuDish/Category` avisan solo si cambia lo
  que el menú muestra (la huella ignora `batchInfoByBranch`, que se reescribe con cada venta de
  lote). Carga inicial: `OrderApp/functions/tools/backfill-bakeos-menu.js` (290 platillos, ~100 KB).
  Abrir la caja cuesta una lectura.
- **Enviar** `enviarOrdenRestaurante` (callable, `OPERATE_POS`) → `crearOrdenExterna` (ComandaYa).
  **El id de la orden lo genera la caja** (`newRestaurantOrderId`) y se conserva en los reintentos:
  la creación es `tx.create` y, si ya existe, contesta la misma orden. **El precio lo pone
  ComandaYa** con sus platillos (`priceByBranch`); la caja solo manda qué, cuántos, opciones y nota.
  La orden nace `Pendiente`, `TAKEAWAY`, con las instancias pagadas y el pago `"Caja Migando"` (el
  puente lo traduce a CASH, que es lo que deja sumarla al carrito), `origin = "BAKEOS"`,
  `billed = false` (factura Migando) e `inventoryPending = true`. El número sale del mismo
  correlativo de los meseros (`order_counters/{branchId}`).
- **Inventario de cocina**: lo descuenta la tablet de cocina (Android), no el servidor
  (`ExternalOrderInventoryWorker`, en `KitchenViewModel`). Reclama la orden en una transacción que
  apaga `inventoryPending` y solo quien la apagó la encola en `InventoryPostProcessor` (mismos
  recibos de Kardex `{orderId}`). Así no hay una segunda versión de la lógica de recetas y lotes.
- **La cuenta de vuelta**: `ingestExternalSale` guarda `externalOrigin = "BAKEOS"`. La caja espera
  la cuenta (`RestaurantOrderUiState.awaiting`) y la mete al carrito cuando aparece en
  `pendingCollections`. A los 90 s avisa si no llegó.
- **Cancelar** (el cliente se fue sin pagar): desde "Cuentas del restaurante", solo las de
  `externalOrigin = BAKEOS` y mientras estén `PENDING_COLLECTION` (`cannotCancel`). La función pone
  la venta en `CANCELLING` **antes** de llamar a ComandaYa (otra caja no la puede cobrar mientras
  tanto, porque `collectPendingSale` exige `PENDING_COLLECTION`). Si falla, vuelve a la lista. Si la
  cuenta todavía no llega, pide esperar: cancelar antes dejaría que el aviso de "creada" llegue
  después del de "cancelada". En ComandaYa: si cocina no la había descontado, no hay nada que
  devolver. Si ya la descontó, `inventoryReturnPending` y cocina la devuelve (`{orderId}_cancel`).
  Si cocina ya la terminó, la comida se hizo y no se devuelve.
- **En ComandaYa** la orden muestra "Tomada en la caja de Migando" en lugar de cobrar, facturar,
  editar y eliminar (`Order.isFromBakeos()`).

Arreglo de paso en el puente: `isPrepaidSettled` leía `inst.isPaid`, pero Kotlin guarda `paid`
(`@PropertyName`). Toda orden con cobro anticipado salía como no firme y no llegaba a Migando hasta
que cocina la cerraba.

Pruebas: `functions/restaurantOrderRules.test.js`, `OrderApp/functions/bakeosOrderBuilder.test.js`,
`RestaurantMenuTest`, regla en `rules-tests`.
