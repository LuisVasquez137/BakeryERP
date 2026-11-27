# Reportes y dashboard

> Detalle movido desde CLAUDE.md. Leer antes de tocar este módulo.

## Reportes y Dashboard

Pieza nueva (Fase 1 de reportería). Tres reportes formales + HomeScreen con datos vivos + banner de alertas.

### Permisos (`Permission.kt`, grupo "Reportes")
`VIEW_OPERATIONS_REPORT`, `VIEW_SALES_REPORT`, `VIEW_PRODUCTION_REPORT`, `VIEW_FINANCIAL_REPORT`, `VIEW_INVENTORY_REPORT`. OWNER los hereda implícito. Los permisos de monto (`VIEW_SALES_VALUE`, `VIEW_DISPATCH_VALUE`) siguen controlando si los $ se muestran dentro de cada reporte.

### Agregaciones (cliente, no servidor)
Firestore (y especialmente JS) no tiene group-by. Patrón: cada repo expone `aggregateXxxInRange(...)` que devuelve un `data class XxxSummary` ya agrupado. Viven en `domain/report/ReportSummaries.kt`:

- `SaleRepository.aggregateSalesInRange(companyId, branchIds?, from, until): SalesSummary`
- `ProductionRepository.aggregateProductionInRange(companyId, branchIds?, from, until): ProductionSummary` + `getLotsForBranchInRange(...)`
- `DispatchRepository.aggregateDispatchInRange(companyId, from, until): DispatchSummary` — `inTransitLoss = packedQty − receivedQty` cuando hay SHORT/DAMAGED
- `ExpenseRepository.getExpensesForPeriod(period)` + `aggregateExpensesForPeriod(...): ExpenseSummary` (period = "YYYY-MM"); corta `fromPurchases` vs `standalone`
- `PurchaseRepository.aggregatePurchasesInRange(companyId, from, until): PurchaseSummary` — filtra en memoria (mismo motivo que `getPurchases`: `date` puede ser `Timestamp` o `Long`)
- `PayrollRepository.getPayrollForPeriod(from, until)` + `aggregatePayrollForPeriod(...): PayrollSummary` — itera empleados (no `collectionGroup`) para evitar requerir índice nuevo. APPROVED+PAID solamente.
- `FinishedStockRepository.aggregateMovementsInRange(branchId, from, until): StockMovementSummary`
- `BreadCountRepository.aggregateMermasForMonth(branchId, yearMonth): MermaSummary`

### Reportes (`presentation/reports/`)
- **SalesReport**: día/semana/mes + sucursal. KPIs (ingresos, tickets, ticket promedio, unidades), barras por día, horizontales por método de pago, top productos, cajeros, histograma horario.
- **ProductionReport**: día/semana/mes + planta. KPIs (lotes completados, unidades, % eficiencia, merma en tránsito), paired bars planeado vs producido, por turno, por producto (badge de variación %), discrepancias por sucursal destino.
  Sección **"Cuadre del pan en la planta"** (oct 2026): faltantes/sobrantes de la planta contra
  el conteo del panadero, por pan y por turno, con quién contó y quién cerró el empaque. Lee las
  notas propias de la planta con líneas; si falla, el reporte sale sin la sección. Detalle en
  `distribucion.md`, "Sacar a tienda y el cuadre del resto".
  **Rango en el servidor (30 oct 2026)**: notas, lotes y pedidos tardíos se piden con
  `where productionDate/requestedDate` en `[desde, hasta)` en vez de leer la colección entera
  (el mes de octubre leía ~2,200 docs). Se revisó que esas tres colecciones guardan la fecha como
  número; el filtro en memoria se queda de respaldo. Lo que sigue pesando son las líneas
  (una lectura de subcolección por nota y por lote).
- **FinancialReport**: mensual. KPIs (ingresos, egresos, utilidad operativa, margen %, comprado, salió de caja). P&L card. Ingresos = `SalesSummary.totalRevenue`. Egresos = `ExpenseSummary.total + PayrollSummary.totalEmployerCost`. Utilidad = ingresos − egresos − planilla − mermas. Compras y flujo de caja en secciones aparte (ver abajo). Por sucursal y mermas por razón.

**Las compras entran como FLUJO DE CAJA, no como egreso del P&L.** El reporte no las conocía:
egresos eran gastos + planilla, así que la harina y el azúcar —la mayor salida de efectivo de
una panadería— no aparecían en ningún lado. Restarlas de la utilidad habría sido peor: son un
activo hasta que se venden, y un mes en el que se llena la bodega saldría en pérdida y el
siguiente en ganancia inventada. Por eso viven en dos secciones propias ("Compras del mes" y
"Salida de dinero del mes") y la utilidad operativa queda igual, con una nota que dice cuánto
se compró de inventario y por qué no está ahí.

**El doble conteo es el modo de fallo real, y se evita con dos cortes:**
- `Purchase.inventoryAmount` / `expensedAmount` denormalizan qué parte del total entró a
  inventario (INGREDIENT + RESALE_PRODUCT) y qué parte ya se gastó (SUPPLY + SERVICE, que
  además generaron su propio `Expense`). Van en el encabezado y no se calculan leyendo las
  líneas porque el reporte recorre un mes entero — mismo criterio que `totalAmount`.
- `ExpenseSummary.fromPurchases` / `.standalone` separan los gastos que nacieron de una compra
  de los capturados aparte. El flujo de caja resta `purchases.paidTotal + expenses.standalone`,
  así que el cloro no se resta dos veces.

`Purchase.amountSplit()` deduce el reparto del encabezado cuando los campos faltan: **sin
`lineKinds` es materia prima por definición** (era lo único que el módulo registraba), un solo
grupo de tipos va entero a su lado, y una compra MIXTA anterior al campo cae en
`unclassified` — que la pantalla muestra como "Sin desglosar" en vez de repartirlo a ojo.
Adivinar ahí sería mentir justo en el número que la sección existe para dar.
`functions/tools/backfill-purchases.js` los rellena desde las líneas y resuelve ese caso.

**`paidTotal` es lo abonado de las compras FECHADAS en el mes**, no el efectivo exacto que
salió: un abono de hoy a una factura de agosto cuenta en agosto. Se acepta a sabiendas —
lo contrario obliga a abrir la subcolección de abonos de cada compra— y la pantalla lo dice
en vez de dar a entender que es un flujo de caja exacto. Una compra `PENDING_RECEIPT` no
cuenta: no entró a la bodega ni generó gasto todavía.

Lógica pura en `domain/report/PurchaseAggregation.kt`, con tests en `PurchaseAggregationTest`.

- **Pedido vs. recibido — reporte QUITADO (27 nov 2026).** La Auditoría del pan (`arquitectura/distribucion.md`) muestra lo mismo por día y con quién hizo cada paso; el reporte por período eran lecturas de más. Se borraron la pantalla, su ViewModel, la ruta, el enlace en Reportes y el permiso `VIEW_BRANCH_SUPPLY_REPORT` (los usuarios que lo tenían guardado lo ignoran: los permisos se leen como texto). **Se conservan** `buildBranchSupplyReport`, `loadBranchSupplyData` (ahora en `branchsupply/BranchSupplyData.kt`) y `BranchSupplyTable`, porque los usan la Auditoría y el "Seguimiento" del detalle del pedido. Notas de la lógica que sigue viva:
  - **No hay colección nueva**: la nota de despacho es el puente, porque es lo único que sabe cuánto de un pedido le tocó a cada turno. `buildBranchSupplyReport` (`model/BranchSupplyReport.kt`, tests en `BranchSupplyReportTest`) es lógica pura; `loadBranchSupplyData` hace las lecturas (notas por `getNotesForOrder` + `getNote`, no la colección entera).
  - Enviado solo cuenta notas fuera de DRAFT; recibido y diferencia solo las ya contadas (DELIVERED*). Lo que salió y no se contó se muestra "sin contar" en vez de un 0 que se lea como faltante. Canceladas van aparte.
  - "Los turnos no suman lo pedido" se marca cuando el pedido ya tiene todas sus notas y no cuadran. Si falta la nota del segundo turno (su lote no arrancó; `expectedShiftsForOrder` = 2 para un pedido sin turno a planta de 2 turnos activos) la diferencia es "sin lote todavía", no un reparto roto.
  - **Una pestaña por planta productora** (`PlantSupply`, un `buildBranchSupplyReport` por planta): cada una despacha con sus propios turnos y juntas mezclaban columnas de turnos ajenos y alargaban la lista. KPIs y tabla siguen a la pestaña elegida; sin pestañas si la sucursal le pidió a una sola.
  - Vendido sale de `SalesSummary.unitsByProduct` (nuevo: `topProducts` se corta en 20). Los especiales no tienen ventas.
  - La misma tabla (`BranchSupplyTable`) sale como sección **"Seguimiento"** en el detalle del pedido (`ProductionViewModel.loadOrderSupply`), en cuanto existen notas.

Helpers compartidos en `presentation/reports/shared/ReportComponents.kt`: `ReportPeriodSelector`, `PeriodNavigator`, `BranchFilterRow`, `KpiTile`, `ReportSection`, `VerticalBars`, `PairedBars`, `HorizontalBars`, `EmptyDataNote`.

### HomeScreen renovado
- `HomeViewModel` combina sales/production/stock/dispatch/cash flows. KPIs vivos, gráfica de ventas reales de los últimos 7 días, banner de alertas filtrado por permisos del user.
- Refresh manual vía `HomeViewModel.refresh(user)`; `ensureLoadedFor(user)` carga una vez por
  llave `id|operatorEmployeeId|permisos` (no solo el id: en un equipo de sucursal el id es el de
  la cuenta y no cambia al pasar de una persona a otra).

### Home por persona (oct 2026)
- **Gráficas**: solo con `VIEW_OPERATIONS_REPORT` (etiqueta "Ver gráficas del inicio"). Sin él
  tampoco se piden las agregaciones. "Ver reporte" solo con `VIEW_SALES_REPORT`. Recordar: en un
  equipo, el permiso efectivo = cuenta ∩ colaborador. Detalle en "Gráficas del inicio" abajo.
- **Reportes** salieron del Home a un módulo propio (Administración → "Reportes",
  `ReportsHubScreen`, ruta `reports`). Aparece si ve al menos uno (`User.canSeeAnyReport()`);
  cada reporte conserva su `RequirePermission`.
- **Accesos directos**: donde estaba la fila de reportes. Por PERSONA, no por cuenta:
  `companies/{c}/homeShortcuts/{ownerKey}` con `ownerKey` = `emp_{employeeId}` (PIN o ficha ligada
  por `Employee.userId`) o `user_{uid}` si no tiene ficha. Se guardan títulos de módulo y al pintar
  se filtran por `hasModuleAccess`: quitar un permiso esconde el acceso sin limpiar nada. Ojo: los
  títulos del lanzador son la llave; renombrar un módulo deja huérfanos los accesos guardados.
  Cae en la regla general de colecciones (no hubo que tocar `firestore.rules`).
- **Buscador de módulos**: arriba, bajo el saludo. Al escribir se esconden alertas, gráficas,
  accesos y los módulos que no coinciden. Busca en título, subtítulo, sección y `ModuleItem.keywords`
  (sinónimos sin tilde: "fiado" → Créditos); cada palabra debe aparecer, sin tildes ni stopwords.
  Al agregar un módulo nuevo, ponerle sus palabras clave.
- **Perfil**: tocar la foto (de la ficha del colaborador primero, luego la de la cuenta) abre nombre,
  puesto y sucursal; puede corregir nombre, teléfono, teléfono adicional y correo
  (`EmployeeRepository.updateEmployeeContact`, escritura parcial). El nombre nuevo pasa a la
  sesión del equipo con `AuthViewModel.renameOperator` sin pedir PIN.

### Gráficas del inicio (oct 2026)
Reemplazan los KPIs y las 7 barras (que se veían todas iguales). Código: `home/HomeDashboard.kt`
(modelo + cálculos puros) y `home/DashboardCharts.kt` (dibujo). Carga aparte de las alertas
(`HomeViewModel.loadDashboard`, su propio job): ni unas esperan a las otras.
- **Qué tablero ve cada quien lo decide el alcance, no una configuración**: quien ve UNA sola
  sucursal recibe `HomeDashboard.Branch`; quien ve varias o todas, `HomeDashboard.Owner` filtrado a
  sus sucursales. Una sucursal nueva tiene sus gráficas sin configurar nada.
- **Dueño**: Hoy/Semana/Mes (cada período se pide una vez y se guarda). Línea actual vs. período
  anterior; dona por sucursal con cambio por sucursal; dona de forma de pago + barra pan/restaurante.
  Montos solo con `VIEW_SALES_VALUE`; sin él, porcentajes.
- **Sucursal: nunca montos**, solo % y unidades (decisión del dueño). Anillo "hoy vs. el mismo día
  de la semana pasada a esta hora", horas fuertes (hoy vs. promedio de los últimos 4 días iguales),
  top 5 en unidades, pedido a planta de hoy (notas por destino, con líneas) y pedidos de clientes
  de hoy/mañana. Consultas por sucursal: `getNotesForDestination`, `getOrdersForDeliveryBranch`.
- **Comparar a la misma hora**: el último día del período anterior se recorta con su histograma por
  hora (`salesUpTo`); sin eso, cada mañana el inicio diría que se vende menos. El cambio por sucursal
  usa el mismo recorte repartido en proporción (los resúmenes no traen horas por sucursal).
- **Espacio**: teléfono = carrusel de tarjetas del mismo alto (la siguiente se asoma); ≥600dp =
  cuadrícula con todo a la vista.
  El carrusel avanza solo cada 8 s (las alertas rotan cada 6, a propósito distinto), siempre hacia la
  izquierda (páginas "infinitas"); se detiene 20 s al tocarlo o arrastrarlo y no avanza mientras se
  desplaza el Home.
- **Animación**: el Home no la espera; mientras cargan hay una tarjeta vacía del mismo alto. Cada
  tarjeta se dibuja una vez (`rememberEntryProgress`, llaves guardadas con `rememberSaveable`): al
  volver de otra pantalla no se repite; cambiar de período sí.

### Pendientes, actualizar y cumpleaños (oct 2026)
Código: `home/HomePersonal.kt` (cálculos puros) y `home/HomePersonalUi.kt`.
- **"Pendientes para ti"**: no repite las alertas; es lo que le toca a LA PERSONA, con botón al
  módulo (sin permiso al módulo se muestra sin botón). Fuentes: asistencia (si hoy está en
  `workDays`, ya pasó `startTime` y no hay marca → "Marcar" solo con `MANAGE_EMPLOYEES`, si no "en el
  kiosko"); pedido de planta ARRIVED ("Recibir") o IN_TRANSIT; su caja abierta desde otro día
  (`openedByEmployeeId` con PIN, `cashierId` sin PIN); pedidos de clientes de hoy. Pedido de planta y
  de clientes solo para quien NO ve todas las sucursales (al dueño le llegan como alertas).
- **Deslizar para actualizar** (`PullToRefreshBox` → `HomeViewModel.pullToRefresh`) recarga alertas,
  gráficas, pendientes y cumpleaños. "Actualizado hace X min" bajo el saludo; también se toca.
- **Cumpleaños**: tarjeta "Esta semana cumplen años" (lunes a domingo, fotos encimadas, "¡Hoy cumple
  años…!" si toca); al tocarla, diálogo con todos los del mes por día. Sin cumpleaños en la semana
  queda una línea "Cumpleaños de octubre · N"; sin ninguno no ocupa espacio. `birthDate` se lee en
  UTC (el selector guarda medianoche UTC); 29 feb se celebra el 28 en años no bisiestos. Solo
  colaboradores activos.
  Son de TODA la empresa y los ve cualquiera (sin permiso), con la sucursal de cada quien. Módulo
  "Cumpleaños" (Administración, ruta `birthdays`, `BirthdaysScreen`): el año mes a mes, abre en el
  mes en curso; usa `Birthdays.allYear` ya cargado por el Home. Si el mes está vacío, la línea del
  Home lleva a esa pantalla; el diálogo del mes también tiene "Ver todo el año".

### Barra de estado (oct 2026)
Íconos del sistema blancos por defecto (`enableEdgeToEdge(SystemBarStyle.dark(...))`); las pantallas
de auth piden oscuros con `StatusBarIcons(darkIcons = true)` y al salir vuelven a blancos
(`DisposableEffect`). Antes el splash los dejaba negros toda la sesión.

### Barra inferior del Home (20 nov 2026)

El Home tiene 4 pestañas en una `NavigationBar` (`HomeBottomBar` en `HomeScreen.kt`): **Inicio**, **Módulos**, **Avisos**, **Yo**.

- **Solo en el Home.** Al entrar a un módulo la barra desaparece: no le quita alto al POS ni choca con las barras fijas de los formularios. No hay pila de navegación por pestaña.
- **La misma barra para todos.** Lo que cambia por permisos es lo que hay dentro de cada pestaña. Se descartó una pestaña "Panel" solo para quien ve gráficas: el dueño quiere las gráficas en Inicio, y una pestaña que aparece o desaparece según el PIN confunde en el equipo compartido.
- **Inicio**: saludo → barra de operador → **Mis accesos en chico** (4 por fila, ícono + nombre, como la pantalla del teléfono) → gráficas → pendientes → avisos del banner → cumpleaños. Los accesos van primero pero en chico, para que las gráficas sigan cabiendo en la primera pantalla.
- **Módulos**: buscador + las 4 secciones (el buscador ya no está en Inicio).
- **Avisos**: la bandeja a pantalla completa (`NotificationsContent`, extraída de `NotificationsSheet`). La campana y el menú ⋮ de la barra superior se quitaron.
- **Yo**: perfil (abre `ProfileDialog`), cambiar de persona, Mi cuenta, asistencia, cumpleaños, editar accesos, compartir código, cerrar sesión.
- **Abrir Avisos = visto.** Al entrar a la pestaña se marca todo leído (`markAllAsRead`, con guarda `marking` en el ViewModel para no repetir escrituras), así el número del botón se limpia. Antes solo bajaba al tocar cada aviso y con 10+ parecía que nunca se habían visto. Lo que llegó sin ver se sigue resaltando durante esa visita (`seenThisVisit`).
- La pestaña va por nombre en `rememberSaveable` (al volver de un módulo se cae en la misma), cada pestaña tiene su propio `LazyListState`, tocar la pestaña en la que ya se está sube al principio y Atrás fuera de Inicio regresa a Inicio (`BackHandler` de `org.jetbrains.compose.ui:ui-backhandler`).

### Banner de alertas (`presentation/home/AlertsBanner.kt`)
Banner rotatorio cada 6s entre alertas. Tap → navega a módulo correspondiente. Pager dots si hay >1. Color de borde por severity. Si `alerts.isEmpty()` no se renderiza.

**Modelos**: `domain/report/HomeAlert.kt` con `AlertSeverity` (INFO/WARNING/CRITICAL) y `AlertTarget` (enum que mapea a `Screen` desde HomeScreen — evita acoplar `domain/` con `navigation/`).

**Tipos de alerta** (cada uno gateado por permiso, computados in-memory en HomeViewModel):

| Alerta | Datos fuente | Permiso |
|---|---|---|
| Stock bajo | `BranchStock < ingredient.stockAlert` | `VIEW_INGREDIENTS` |
| Mantenimiento próximo | `FixedAsset.nextMaintenanceDate ≤ +7d` | `VIEW_ASSETS` |
| Despacho sin acuse | `DispatchNote.status==IN_TRANSIT && now − packedAt > 12h` | `MANAGE_DELIVERY_RUNS` o `DISPATCH_PACK` |
| Lote estancado | `ProductionLot.status==IN_PROGRESS && productionDate < hoy` | `MANAGE_PRODUCTION_LOTS` |
| Pedido tardío PENDING | `ProductionOrder.isLateOrder && status==PENDING` | `MANAGE_PRODUCTION_LOTS` |
| Caja abierta vencida | `CashSession.status==OPEN && now − openedAt > 14h` | `SPOT_CHECK_CASH` o `MANAGE_DAILY_CASH_CLOSE` |
| Precio sin definir | `DispatchNote.hasPriceMissing` en DRAFT/READY | `MANAGE_PRICE_LISTS` |

No hay colección `alerts/` en Firestore — son proyecciones derivadas. Evita sincronización y stale data.

---

## Costo por producto (oct 2026)

Paso 3 de `arquitectura/propuesta-rentabilidad-por-sucursal.md`. Home → "Costo por producto" (permiso `VIEW_FINANCIAL_REPORT`: el costo es dato financiero). Cálculo puro en `domain/MaterialCost.kt` (pruebas en `MaterialCostTest`), pantalla en `presentation/reports/productcost/`.

- **Todo en Q por gramo.** La receta es % del panadero (razón entre pesos) y el producto declara peso en crudo: el gramo es la única unidad común. Masa: `Σ(% × Q/g) ÷ Σ%`, la misma proporción de la receta escalada.
- **Precio del insumo** (`ingredientGramPrices`): promedio ponderado por cantidad de las líneas INGREDIENT de las compras de los últimos 90 días; si no hubo compra, la presentación predeterminada. Sin ninguno, o con unidad que no pasa a gramos ("Bote"), queda FUERA del mapa — no se inventa.
- **Producto** (`productMaterialCost`) = peso en crudo × Q/g de su receta (por `yields`) + `doughFillings` × Q/g de esa otra masa + `decorations` × Q/g (preparación: costo del lote ÷ peso; o insumo comprado). Solo productos propios activos; reventa y productos ligados a insumo quedan fuera (su costo es el de compra).
- **Huecos visibles, no escondidos**: sin receta / sin peso en crudo / receta vacía → sin costo (pestaña Pendientes). Insumo sin precio → cuenta Q0, el costo sale pero marcado "corto" y nombra el insumo (pestaña Insumos ordena por productos afectados).
- **Lecturas**: `getRecipesWithYields` no trae componentes → `getRecipe` solo de las recetas que producen algo o son masa de relleno; `getLines` solo de compras del periodo cuyo `itemIds` trae materia prima.
- Esponja/prefermento no se costea aparte: son los mismos insumos de la masa.
- Datos al 10 oct 2026: pan 54/60 con receta y 55 con peso; repostería y pastelería sin peso en crudo y con recetas "de relleno" (solo harina+agua) → carga de datos pendiente antes del paso 4.

## Costo estándar (oct 2026)

Paso 4 de `arquitectura/propuesta-rentabilidad-por-sucursal.md`. Home → "Costo estándar" (ver: `VIEW_FINANCIAL_REPORT`; congelar: `MANAGE_PRICE_LISTS`, también en `firestore.rules`). Cálculo puro en `domain/StandardCost.kt` (tests `StandardCostTest`), pantalla y VM en `presentation/reports/productcost/`.

- **Costo de un mes = datos del mes ANTERIOR, congelado.** El dueño elige el mes (actual o siguiente), revisa y congela. Todos los despachos del mes usan el mismo número; la diferencia contra lo real queda en la planta.
- **Gastos de planta** (`plantExpenses`): los `Expense` del mes × `plantShare` (sin tienda, con su parte de local compartido, sin Generales/Reparto). La materia prima no está aquí: entra a inventario, no a gastos.
- **Planilla** (`plantPayroll`): por colaborador cargado a la planta, su nómina registrada del mes (bruto) o, si no hay, su salario base, **más las prestaciones al mes** que el dueño fija en la ficha (`Employee.monthlyBenefits`: bonificación, aguinaldo y bono 14 repartidos, alimentación). **Sin IGSS patronal** (decisión del dueño). Ojo: si un mes se registra nómina con bonificaciones, las prestaciones se suman igual. La nómina casi no se registra; sin el salario base el pan saldría regalado.
- **Masa** (`plantDough`): líneas de lotes no cancelados del mes, producido (o planeado) × (peso en crudo + rellenos). Líneas sin peso se cuentan y se avisan: su masa falta y la tasa sale más alta. Menos de 50 kg en el mes = sin tasa (`MIN_DOUGH_GRAMS_FOR_RATE`).
- **Producto** = materia prima (`MaterialCostLoader`, el mismo cálculo de "Costo por producto") + tasa de su planta × gramos de masa. Su planta = la que más masa le sacó en el mes, o la única que lo tiene asignado. Sin materia prima, sin planta o con planta sin tasa → sin costo, y se despacha con la lista.
- **Persistencia**: `standardCostPeriods/{YYYY-MM}` (plantas como arreglos paralelos) y `standardCosts/{YYYY-MM}_{productId}` plano. Volver a congelar reescribe y borra los productos que salieron; el encabezado se escribe al final.
- **Despacho**: `resolveWholesalePrice` mira primero `standardCosts/{mes actual}_{producto}` (`PriceSource.STANDARD_COST`); si no hay, sigue la cascada de la lista "Sucursales". Las notas ya creadas guardaron su precio y no cambian.
- Pendiente: repostería sin peso en crudo → su planta no tiene tasa y sus productos van con lista; varianza real vs estándar es parte del reporte del paso 6.

## Costo de reparto (oct 2026)

Paso 5 de `propuesta-rentabilidad-por-sucursal.md`. Pantalla "Costo de reparto" (Home → reportes,
`VIEW_FINANCIAL_REPORT`), cálculo en `domain/DeliveryCost.kt`, tests en `DeliveryCostTest`.
- **Costo del mes** = gastos con `costCenter = DELIVERY` del periodo + sueldo/nómina + prestaciones
  de los colaboradores marcados Reparto (`Employee.monthlyCost`, la misma regla que la planilla de
  planta: sin IGSS).
- **Se reparte por entregas**, no por valor: una entrega = (tienda destino, día de producción,
  turno). Pan y repostería del mismo turno son una sola; día y noche son dos.
- **Se cuenta desde las notas de despacho, no desde `deliveryRuns`**: en sep–oct 2026 casi todos
  los repartos quedaron PENDING y ~25% de las notas salieron sin reparto. Cuenta la nota que ya
  salió (IN_TRANSIT, ARRIVED, DELIVERED*). La de la planta a su propia tienda
  (`origin == destination`) no viaja y no cuenta.
- Mes real (no estándar): se ve el mes en curso y los dos anteriores. El reporte del paso 6 lo usa
  como "su parte del reparto" de cada tienda.
- Avisos en pantalla si nadie está marcado Reparto o no hay gastos de Reparto en el mes.

## Resultado por sucursal (oct 2026)

Paso 6 de `propuesta-rentabilidad-por-sucursal.md` (tabla de la sección 2.4). Pantalla "Por
sucursal" (Home → reportes, `VIEW_FINANCIAL_REPORT`), cálculo puro en `domain/BranchResult.kt`
(`branchResults`), tests en `BranchResultTest`. Mes real; se ven el mes en curso y los dos anteriores.
- **Tienda** = ventas de caja (`aggregateSalesInRange().byBranch`, resúmenes diarios) − pan recibido
  (`totalValueWholesale` de las notas que ya salieron) − reventa comprada − insumos comprados (solo si
  no produce) − gastos − planilla − su parte del reparto (paso 5) = **aporte**.
- **Planta** = lo despachado (mismas notas, por origen) − insumos comprados (líneas INGREDIENT con su
  `effectiveBranchId`) − gastos − planilla. Con costo estándar congelado es su eficiencia.
- **Sucursal que produce y vende** sale dos veces: "Planta X" y "Tienda X", con `plantShare` /
  `storeShare` (= 1 − plantShare) para gastos y personas. Su pan recibido es la nota que la planta se
  manda a sí misma (`markAsLocalDispatch`): por eso la opción A no necesitó despachos extra.
- **Generales** no se reparten: gastos y planilla GENERAL; además "reparto sin entregas" (mes sin
  notas que salieron) y lo de sucursales borradas, para que la suma no pierda nada.
- **Regla de control**: `companyCheck` = ventas − inventario comprado − gastos − planilla, sin
  sucursales. Los despachos son internos y se cancelan. Si la suma de columnas difiere > Q1, la
  pantalla lo dice en rojo.
- Compras: cuentan el mes en que se **recibieron** (`PENDING_RECEIPT` no), no cuando se consumieron.
  Suministros y servicios no se leen de la compra: ya son `Expense` (no contar dos veces).
- Notas a cliente (`destinationType = CUSTOMER`) no entran: no son de ninguna tienda.
- Avisos: mes sin costo estándar congelado (el pan va a lista "Sucursales": tiendas y plantas no
  son reales todavía, el total sí); tienda que recibió pan sin ventas en caja.
- Costo: lee las líneas de cada compra del mes (una lectura por compra). Aceptable para un reporte
  mensual; si pesa, denormalizar en el encabezado el monto de reventa/insumo por sucursal.

### Restaurante como renglón + huevo/leche a la tienda (16 nov 2026)
- `BranchCapability.HAS_RESTAURANT` (Bombero, Democracia, Almolonga, puesto con `functions/tools/set-restaurant-capability-2026-11-16.js`) y `CostCenter.RESTAURANT`: `plantShare` y `storeShare` dan 0, `isCookingGas` es false (marcado Restaurante es todo de la cocina, sin reparto). Se ofrece en Anotar gasto (`expenseTargetOptions`, junto con Pachería que faltaba), factura, gasto viejo y ficha del colaborador.
- `RestaurantResult` por sucursal = ventas del canal RESTAURANT (`BranchSalesStat.byChannel`, ya no se le cuentan a la tienda) − pan de platillos y salidas "Para el restaurante" (`restaurantConsumptionCostInRange`, Kardex `CONSUMO_RESTAURANTE` a costo) − huevo de la cocina (líneas con insumo de `CounterRemovalKind.RESTAURANT`) − gastos y planilla RESTAURANT − su % de gas. El renglón existe si la sucursal está marcada o tiene algo suyo.
- **Huevo y leche vendidos**: en planta con tienda la compra entra a la planta; lo vendido (`BranchSalesStat.unitsByProduct` × `ingredientUnitsPerSale` × `costPerStockUnit` **de hoy**, el resumen diario no guarda costo) pasa de planta (`toStore`) a tienda (`ingredientsFromPlant`). En tienda sin planta ya es suyo. El huevo de la cocina sale de la planta si la hay, si no de la tienda; el pan, de la tienda (`toRestaurant`).
- Todo son movimientos internos: `companyCheck` no cambia; si una mitad no se lista, `unlistedInternal` compensa en Generales.
- Pendiente: insumos de comida que el restaurante compra como INGREDIENT siguen yendo a planta/tienda (no hay centro de costo en líneas de inventario).

### Pachería y reparto del gas en el costo estándar (12 nov 2026)
- **Reparto de gastos** (`model/CostSplit.kt`, `costSplits/{branchId}`, pantalla `CostSplitScreen` desde Costo estándar). Por sucursal: % del gas del cilindro para Pan, Pachería, Restaurante y Tienda (suma 100, o todo en 0 = sin reparto), más la luz al mes de la pachería. Guardar pide `MANAGE_PRICE_LISTS` en la app; por ahora la regla genérica de colecciones no pone ninguna guarda.
- **Qué es gas**: `Expense.isCookingGas` = categoría `ExpenseCategory.GAS` ("Gas de cocina (cilindro)", 13 nov 2026) o, para lo anotado antes, el nombre (`looksLikeCookingGas`: "Gas", "Gas propano", "cilindro"; la gasolina no cuenta). En "Anotar gasto", escribir "gas" pone la categoría sola si estaba en Otros/Transporte/Mantenimiento. Generales y Reparto nunca se reparten.
- **Rendimiento de la pantalla**: el cálculo son ~600 lecturas (líneas de cada lote del mes y de cada compra de 90 días, presentaciones de insumos, recetas). Corre en `Dispatchers.Default` (en el hilo principal trababa el scroll) y `StandardCostViewModel.load` no repite si ya calculó la misma empresa/mes/permiso; `force = true` desde Actualizar, guardar reparto y congelar. Costo por producto (`ProductCostViewModel.reload`) igual en `Dispatchers.Default`.
- **Paches sin lote** (13 nov 2026): `BranchCostSplit.manualPaches` + `manualPachesPeriod`, campo en la tarjeta de la pachería de "Reparto de gastos", siempre del mes en curso. Se suman a los paches equivalentes solo cuando el mes de los datos coincide (`manualPachesFor`). Guardar con el campo vacío en otro mes no borra lo del mes anterior. Es para el arranque: noviembre 2026 tuvo paches antes de usar lotes.
- **Costo estándar**:
  - `plantExpenses` carga al pan solo su % del gas y le resta la luz de la pachería. Lo que tiene centro de costo `CostCenter.PACHERIA` no entra a la planta, y `plantPayroll` deja fuera a las pacheras.
  - La pachería es una planta propia (`PacheriaMonthCost`): pacheras + su % de gas + luz + gastos de Pachería, dividido entre los **paches equivalentes** del mes (lotes de área Pachería). Un espinazo vale `recipePiecesFor(id, 1.0)` = 1.67.
  - Sus productos cargan esa tasa × su equivalencia, con `plantName = "Pachería"`. Sus lotes no cuentan como masa de pan.
- **Pago por día**: `PayFrequency.DAILY`; "Jornal" en la ficha ahora significa por día (antes contaba como semanal; solo lo tenía Blanca, que es pachera).
  - El salario es lo de un día. `Employee.workedDays` no se guarda: lo llena `withWorkedDays` desde la asistencia, y `workedDaysOf` cuenta presente = 1 y medio día = 0.5, una vez por día.
  - `monthlyCost` = máx(lo pagado en nómina, pago del día × días). No entra a las corridas de planilla.
  - Si alguien cobra por día y no marcó ningún día, la tarjeta lo avisa.
- **Resultado por sucursal**: el gas con reparto va a la planta (pan + pachería), a la tienda o al renglón **Restaurante** de la sucursal (desde 16 nov; antes a `GeneralResult.restaurantGas`, que ahora solo queda para gas de restaurante sin renglón). Una sucursal que no produce manda su parte de "planta" a la tienda.
- Pendiente: la depreciación de estufas y ollas de la pachería no entra todavía. El congelado no guarda la tasa de la pachería en el encabezado; cada producto sí guarda su `overheadCost`.
