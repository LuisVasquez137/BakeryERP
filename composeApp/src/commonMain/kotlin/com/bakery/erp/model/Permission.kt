package com.bakery.erp.model

enum class Permission {
    // Catálogo
    VIEW_PRODUCTS, EDIT_PRODUCTS,
    VIEW_INGREDIENTS, EDIT_INGREDIENTS,
    VIEW_RECIPES, EDIT_RECIPES,
    VIEW_SUPPLIERS, EDIT_SUPPLIERS,

    // Gastos
    VIEW_EXPENSES,
    ADD_VARIABLE_EXPENSE,
    ADD_GENERAL_EXPENSE,
    MANAGE_FIXED_BUDGET,

    // Compras
    RECEIVE_STOCK,
    MANAGE_PURCHASE_PAYMENTS,
    EDIT_PURCHASES,
    DELETE_PURCHASES,
    VIEW_PURCHASE_TOTALS,

    // Administración
    VIEW_ALL_BRANCHES,
    MANAGE_BRANCHES,
    MANAGE_USERS,

    // Producción
    VIEW_PRODUCTION,
    SEND_PRODUCTION_ORDER,
    MANAGE_PRODUCTION_LOTS,
    MANAGE_PRODUCTION_SHIFTS,
    /**
     * Sacar materia prima de bodega para el trabajo de planta (ver [PlantIssue]).
     *
     * Permiso propio y no reuso de EDIT_INGREDIENTS ni RECEIVE_STOCK a propósito: el
     * punto entero del módulo es que el panadero anote su saco de harina sin poder
     * además editar el catálogo ni ajustar el stock a mano.
     */
    ISSUE_PLANT_MATERIAL,
    /** Pantalla Pachería: ver los pedidos de paches, armar el lote del día, contarlo y terminarlo. */
    MAKE_PACHES,

    // Preparaciones
    VIEW_PREPARATIONS,
    EDIT_PREPARATIONS,
    MANAGE_PREPARATION_BATCHES,

    // Colaboradores
    MANAGE_EMPLOYEES,
    /**
     * Ver y editar cuánto gana cada quien (salario, nómina, rangos de los puestos). Aparte de
     * MANAGE_EMPLOYEES a propósito: la encargada registra a la gente de su sucursal sin
     * enterarse del sueldo de nadie.
     */
    VIEW_EMPLOYEE_SALARY,
    /**
     * Una por pestaña de la ficha del colaborador. MANAGE_EMPLOYEES solo da la lista, el
     * Perfil y el alta/edición; lo demás se reparte para que no todos vean todo (sus
     * papeles, sus faltas, lo que debe).
     */
    VIEW_EMPLOYEE_ATTENDANCE,
    VIEW_EMPLOYEE_DOCUMENTS,
    VIEW_EMPLOYEE_HISTORY,
    VIEW_EMPLOYEE_CREDIT,
    /** Ver la pestaña Acceso (PIN y permisos). Cambiar algo ahí sigue siendo solo OWNER/ADMIN. */
    VIEW_EMPLOYEE_ACCESS,

    // Activos Fijos
    VIEW_ASSETS, EDIT_ASSETS, MANAGE_ASSETS, ADD_ASSET_HISTORY,

    // Precios
    MANAGE_PRICE_LISTS,

    // Distribución
    DISPATCH_PACK,
    MANAGE_DELIVERY_RUNS,
    DRIVE_DELIVERY,
    RECEIVE_DISPATCH,
    MANAGE_FINISHED_STOCK,
    /** Enviar traslados de inventario a otra sucursal. Recibirlos es RECEIVE_DISPATCH. Ver `StockTransfer`. */
    SEND_STOCK_TRANSFER,
    VIEW_DISPATCH_VALUE,

    // Ventas (POS)
    OPERATE_POS,
    VIEW_SALES,
    MANAGE_POS_CONFIG,
    VIEW_SALES_VALUE,
    VOID_SALE,
    MANAGE_DAILY_CASH_CLOSE,
    SPOT_CHECK_CASH,
    /** Bitácora de cajas: aperturas, cierres y entradas al cierre fuera de horario. */
    VIEW_CASH_AUDIT,
    /** Retirar efectivo de la gaveta al cerrar el turno. */
    WITHDRAW_AT_CLOSE,
    /** Sacar efectivo de la gaveta para depositar al banco y adjuntar la boleta. */
    BANK_DEPOSIT,
    /** Perdonar el accidente de otra colaboradora (nunca el propio). Ver `CounterRemoval`. */
    FORGIVE_STAFF_ACCIDENT,
    /** Poner productos en oferta en su sucursal (tope 50%, avisa al dueño). Ver `Promotion`. */
    MANAGE_PROMOTIONS,
    /** Sacar producto para degustación o promoción, a costo y sin cuota. Ver `CounterRemoval`. */
    GIVE_TASTING_SAMPLES,

    // Conteo de pan (cierre de día)
    COUNT_FINISHED_STOCK,
    VIEW_BREAD_COUNTS,

    // Reportes
    VIEW_OPERATIONS_REPORT,
    VIEW_SALES_REPORT,
    VIEW_PRODUCTION_REPORT,
    VIEW_FINANCIAL_REPORT,
    /** Caja general y bancos: ver saldos, recibir retiros, pagar el sueldo del dueño. */
    MANAGE_TREASURY,
    VIEW_INVENTORY_REPORT,
    /**
     * Faltantes del conteo de pan con razón, nota y quién contó (nov 2026). Recibe el aviso
     * cuando una noche falta más de Q50. Es para el dueño: deja ver a quién señalar.
     */
    VIEW_COUNT_SHORTAGES,

    // Pedidos de Clientes
    VIEW_CUSTOMER_ORDERS,
    CREATE_RESELLER_ORDER,
    CREATE_RETAIL_SPECIAL_ORDER,
    CREATE_CAKE_ORDER,
    MANAGE_CUSTOMER_ORDERS,
    MANAGE_EXTERNAL_CUSTOMERS,
    COLLECT_ORDER_PAYMENT,

    // Créditos
    SELL_ON_CREDIT,
    COLLECT_CREDIT_PAYMENT,
    GIVE_EMPLOYEE_ADVANCE,
    MANAGE_CREDIT_ACCOUNTS,
    /** Faltantes de caja, multas y vales a la cuenta de un colaborador (nov 2026). */
    CHARGE_EMPLOYEE_DEBTS;

    val label: String get() = when (this) {
        VIEW_PRODUCTS -> "Ver productos"
        EDIT_PRODUCTS -> "Editar productos"
        VIEW_INGREDIENTS -> "Ver ingredientes"
        EDIT_INGREDIENTS -> "Editar ingredientes"
        VIEW_RECIPES -> "Ver recetas"
        EDIT_RECIPES -> "Editar recetas"
        VIEW_SUPPLIERS -> "Ver proveedores"
        EDIT_SUPPLIERS -> "Editar proveedores"
        VIEW_EXPENSES -> "Ver gastos"
        ADD_VARIABLE_EXPENSE -> "Anotar gastos de su caja"
        ADD_GENERAL_EXPENSE -> "Anotar gastos de caja general"
        MANAGE_FIXED_BUDGET -> "Gestionar presupuesto fijo"
        RECEIVE_STOCK -> "Ingresar materia prima"
        MANAGE_PURCHASE_PAYMENTS -> "Registrar pagos a proveedores"
        EDIT_PURCHASES -> "Editar compras registradas"
        DELETE_PURCHASES -> "Eliminar compras"
        VIEW_PURCHASE_TOTALS -> "Ver totales y deudas de compras"
        VIEW_ALL_BRANCHES -> "Ver todas las sucursales"
        MANAGE_BRANCHES -> "Gestionar sucursales"
        MANAGE_USERS -> "Gestionar usuarios"
        VIEW_PRODUCTION -> "Ver producción"
        SEND_PRODUCTION_ORDER -> "Enviar pedidos de producción"
        MANAGE_PRODUCTION_LOTS -> "Gestionar lotes de producción"
        MANAGE_PRODUCTION_SHIFTS -> "Configurar turnos de producción"
        ISSUE_PLANT_MATERIAL -> "Anotar material de planta"
        MAKE_PACHES -> "Hacer paches (Pachería)"
        VIEW_PREPARATIONS -> "Ver preparaciones"
        EDIT_PREPARATIONS -> "Editar preparaciones"
        MANAGE_PREPARATION_BATCHES -> "Producir lotes de preparación"
        MANAGE_EMPLOYEES -> "Gestionar colaboradores"
        VIEW_EMPLOYEE_SALARY -> "Ver y editar salarios"
        VIEW_EMPLOYEE_ATTENDANCE -> "Ver asistencia de colaboradores"
        VIEW_EMPLOYEE_DOCUMENTS -> "Ver y adjuntar documentos de colaboradores"
        VIEW_EMPLOYEE_HISTORY -> "Ver historial de colaboradores"
        VIEW_EMPLOYEE_CREDIT -> "Ver créditos de colaboradores"
        VIEW_EMPLOYEE_ACCESS -> "Ver acceso (PIN) de colaboradores"
        VIEW_ASSETS -> "Ver activos fijos"
        EDIT_ASSETS -> "Crear y editar activos"
        MANAGE_ASSETS -> "Eliminar, dar de baja y transferir"
        ADD_ASSET_HISTORY -> "Registrar mantenimientos y reparaciones"
        MANAGE_PRICE_LISTS -> "Gestionar listas de precios"
        DISPATCH_PACK -> "Empacar despachos en planta"
        MANAGE_DELIVERY_RUNS -> "Gestionar hojas de reparto"
        DRIVE_DELIVERY -> "Repartidor"
        RECEIVE_DISPATCH -> "Recibir despachos en sucursal"
        MANAGE_FINISHED_STOCK -> "Ajustar inventario de producto terminado"
        SEND_STOCK_TRANSFER -> "Enviar traslados a otra sucursal"
        VIEW_DISPATCH_VALUE -> "Ver valor monetario en despachos"
        OPERATE_POS -> "Operar punto de venta"
        VIEW_SALES -> "Ver historial de ventas"
        MANAGE_POS_CONFIG -> "Configurar cajas y grupos rápidos"
        VIEW_SALES_VALUE -> "Ver montos en historial de ventas"
        VOID_SALE -> "Anular ventas"
        MANAGE_DAILY_CASH_CLOSE -> "Resumen de cajas del día"
        SPOT_CHECK_CASH -> "Cuadre sorpresa de caja"
        VIEW_CASH_AUDIT -> "Bitácora de cajas"
        WITHDRAW_AT_CLOSE -> "Retirar efectivo al cerrar caja"
        BANK_DEPOSIT -> "Depositar al banco desde la caja"
        FORGIVE_STAFF_ACCIDENT -> "Perdonar accidentes de colaboradores"
        MANAGE_PROMOTIONS -> "Poner productos en oferta"
        GIVE_TASTING_SAMPLES -> "Sacar para degustación o promoción"
        COUNT_FINISHED_STOCK -> "Conteo de pan al cierre"
        VIEW_BREAD_COUNTS -> "Ver conteos de pan"
        VIEW_OPERATIONS_REPORT -> "Ver gráficas del inicio"
        VIEW_SALES_REPORT -> "Ver reporte de ventas"
        VIEW_PRODUCTION_REPORT -> "Ver reporte de producción"
        VIEW_FINANCIAL_REPORT -> "Ver reporte financiero"
        MANAGE_TREASURY -> "Tesorería (caja general y bancos)"
        VIEW_INVENTORY_REPORT -> "Ver reporte de inventario"
        VIEW_COUNT_SHORTAGES -> "Ver faltantes del conteo"
        VIEW_CUSTOMER_ORDERS -> "Ver pedidos de clientes"
        CREATE_RESELLER_ORDER -> "Crear pedido de revendedor"
        CREATE_RETAIL_SPECIAL_ORDER -> "Crear encargo de cliente"
        CREATE_CAKE_ORDER -> "Crear encargo de pastel"
        MANAGE_CUSTOMER_ORDERS -> "Confirmar y gestionar pedidos de clientes"
        MANAGE_EXTERNAL_CUSTOMERS -> "Gestionar clientes externos y revendedores"
        COLLECT_ORDER_PAYMENT -> "Cobrar anticipos y saldos de pedidos"
        SELL_ON_CREDIT -> "Vender a crédito"
        COLLECT_CREDIT_PAYMENT -> "Cobrar créditos en caja"
        GIVE_EMPLOYEE_ADVANCE -> "Dar adelantos a colaboradores"
        MANAGE_CREDIT_ACCOUNTS -> "Administrar cuentas de crédito"
        CHARGE_EMPLOYEE_DEBTS -> "Apuntar faltantes, multas y vales a colaboradores"
    }

    val description: String get() = when (this) {
        VIEW_PRODUCTS -> "Puede explorar el catálogo de productos"
        EDIT_PRODUCTS -> "Puede crear y editar productos"
        VIEW_INGREDIENTS -> "Puede explorar el catálogo de ingredientes y ver el stock"
        EDIT_INGREDIENTS -> "Puede crear y editar ingredientes"
        VIEW_RECIPES -> "Puede ver las recetas y sus ingredientes"
        EDIT_RECIPES -> "Puede crear y editar recetas"
        VIEW_SUPPLIERS -> "Puede ver el listado de proveedores"
        EDIT_SUPPLIERS -> "Puede crear y editar proveedores"
        VIEW_EXPENSES -> "Puede ver los gastos variables y presupuesto fijo"
        ADD_VARIABLE_EXPENSE -> "Puede anotar lo que se paga desde la caja que está operando: sale de su gaveta y le tiene que faltar al cuadrar"
        ADD_GENERAL_EXPENSE -> "Puede anotar gastos que NO salen de ninguna gaveta — caja general o del bolsillo del dueño. Es el acceso directo de Operaciones y el de Gastos"
        MANAGE_FIXED_BUDGET -> "Puede configurar y editar el presupuesto fijo"
        RECEIVE_STOCK -> "Puede registrar compras e ingreso de materia prima"
        MANAGE_PURCHASE_PAYMENTS -> "Puede abonar y saldar facturas de proveedor"
        EDIT_PURCHASES -> "Puede corregir una compra ya registrada; el inventario se ajusta por diferencia"
        DELETE_PURCHASES -> "Puede eliminar una compra y revertir su ingreso al inventario"
        VIEW_PURCHASE_TOTALS -> "Puede ver en la lista de compras cuánto se compró, cuánto se debe y cuánto está vencido, en total y por proveedor"
        VIEW_ALL_BRANCHES -> "Puede ver todas las sucursales de la empresa"
        MANAGE_BRANCHES -> "Puede crear, editar y eliminar sucursales"
        MANAGE_USERS -> "Puede gestionar usuarios y asignar permisos"
        VIEW_PRODUCTION -> "Puede ver pedidos y lotes de producción"
        SEND_PRODUCTION_ORDER -> "Puede crear pedidos de producción para las plantas"
        MANAGE_PRODUCTION_LOTS -> "Puede crear, ejecutar y completar lotes de producción"
        MANAGE_PRODUCTION_SHIFTS -> "Puede configurar los turnos de producción por planta"
        MAKE_PACHES -> "Puede abrir la Pachería: ver lo que pidieron las sucursales, armar el lote de paches, contarlo y terminarlo. No ve los lotes del pan"
        ISSUE_PLANT_MATERIAL -> "Puede anotar el material que se usa en planta fuera de las recetas (harina para enharinar, manteca para engrasar) y descontarlo del inventario con un motivo"
        VIEW_PREPARATIONS -> "Puede ver las preparaciones (concha, rellenos, etc.)"
        EDIT_PREPARATIONS -> "Puede crear y editar preparaciones"
        MANAGE_PREPARATION_BATCHES -> "Puede producir lotes de preparación y descontar inventario"
        MANAGE_EMPLOYEES -> "Puede gestionar la información de los colaboradores"
        VIEW_EMPLOYEE_SALARY -> "Puede ver y editar el salario de los colaboradores, su nómina y los rangos de salario de los puestos"
        VIEW_EMPLOYEE_ATTENDANCE -> "Puede ver la pestaña Asistencia en la ficha del colaborador"
        VIEW_EMPLOYEE_DOCUMENTS -> "Puede ver, adjuntar y borrar los documentos del colaborador (DPI, antecedentes, contrato…)"
        VIEW_EMPLOYEE_HISTORY -> "Puede ver y agregar eventos en el historial del colaborador"
        VIEW_EMPLOYEE_CREDIT -> "Puede ver la cuenta de crédito del colaborador (fiados y adelantos)"
        VIEW_EMPLOYEE_ACCESS -> "Puede ver la pestaña Acceso del colaborador; cambiar el PIN o permisos sigue siendo del dueño o administrador"
        VIEW_ASSETS -> "Puede ver el inventario de activos fijos de la empresa"
        EDIT_ASSETS -> "Puede crear y editar activos fijos"
        MANAGE_ASSETS -> "Puede eliminar, dar de baja, vender y transferir activos"
        ADD_ASSET_HISTORY -> "Puede registrar mantenimientos, reparaciones y demás eventos en el historial de un activo"
        MANAGE_PRICE_LISTS -> "Puede crear, editar y eliminar listas de precios y definir precios por canal"
        DISPATCH_PACK -> "Puede armar y cerrar despachos en planta (contar y empacar producto)"
        MANAGE_DELIVERY_RUNS -> "Puede crear hojas de reparto y asignar repartidor y vehículo"
        DRIVE_DELIVERY -> "Puede ver y completar las hojas de reparto que le sean asignadas"
        RECEIVE_DISPATCH -> "Puede recibir y verificar despachos en sucursal de venta"
        MANAGE_FINISHED_STOCK -> "Puede registrar mermas y ajustes al inventario de producto terminado en sucursal"
        SEND_STOCK_TRANSFER -> "Puede mandar pan, reventa o insumos de su sucursal a otra (sale de su inventario y entra al de la otra cuando la reciben) y cancelar el traslado mientras no lo reciban"
        VIEW_DISPATCH_VALUE -> "Puede ver el precio unitario y el total monetario de las notas de despacho"
        OPERATE_POS -> "Puede abrir caja, registrar ventas y cerrar la sesión de caja al final del turno"
        VIEW_SALES -> "Puede consultar el historial de ventas y los detalles de cada transacción"
        MANAGE_POS_CONFIG -> "Puede configurar cajas registradoras y grupos rápidos de venta por precio"
        VIEW_SALES_VALUE -> "Puede ver los montos monetarios en el historial de ventas (sin este permiso solo ve el conteo)"
        VOID_SALE -> "Puede anular ventas cobradas del turno abierto (devuelve inventario y dinero, anula la factura y avisa al dueño) y corregir facturas"
        MANAGE_DAILY_CASH_CLOSE -> "Ve el resumen de cajas del día por sucursal (en Reportes) y puede cerrar una caja que otra persona dejó abierta"
        SPOT_CHECK_CASH -> "Puede hacer cuadres sorpresa a cualquier caja abierta sin cerrarla (auditoría en caliente para owners y supervisores)"
        VIEW_CASH_AUDIT -> "Puede ver la bitácora de cajas por sucursal y recibe el aviso cuando alguien entra al cierre fuera del horario de esa caja"
        WITHDRAW_AT_CLOSE -> "Puede sacar efectivo de la gaveta al cerrar el turno; lo que queda pasa al siguiente turno o al día siguiente"
        MANAGE_PROMOTIONS -> "Puede poner productos en oferta en su sucursal (por cantidad, fechas, días u horario), hasta 50% de descuento. El dueño recibe aviso de cada oferta"
        GIVE_TASTING_SAMPLES -> "Puede sacar producto de la estantería para degustación o promoción (por ejemplo, paches para dar a probar). Sale a costo, sin cuota de regalos, y en los reportes va aparte como gasto de promoción"
        FORGIVE_STAFF_ACCIDENT -> "Puede perdonar el cobro de producto que a otra colaboradora se le cayó o arruinó en el mostrador. Nunca el suyo propio: ése lo decide el dueño, que recibe aviso"
        BANK_DEPOSIT -> "Puede sacar efectivo de la gaveta para llevarlo al banco (a medio turno o al cerrar) y adjuntar la foto de la boleta; el dueño recibe aviso"
        COUNT_FINISHED_STOCK -> "Puede contar físicamente el pan al cierre del día y aplicar mermas automáticas por las diferencias"
        VIEW_BREAD_COUNTS -> "Puede consultar el historial de conteos de pan y sus mermas"
        VIEW_OPERATIONS_REPORT -> "Puede ver en la pantalla de inicio las cifras del día (ventas, lotes, stock bajo) y la gráfica de ventas de la semana"
        VIEW_SALES_REPORT -> "Puede consultar el reporte formal de ventas: ingresos por día, método de pago, cajero, producto y hora"
        VIEW_PRODUCTION_REPORT -> "Puede consultar el reporte formal de producción: planeado vs producido, eficiencia, mermas en tránsito y discrepancias"
        MANAGE_TREASURY -> "Puede ver cuánto dinero hay en la caja general y en cada banco, recibir los retiros de las cajas, anotar retiros y aportes del dueño y pagar su sueldo"
        VIEW_FINANCIAL_REPORT -> "Puede consultar el estado financiero del mes, el costo de cada producto, el costo estándar, el costo de reparto y lo que gana cada sucursal"
        VIEW_INVENTORY_REPORT -> "Puede consultar el reporte de inventario: rotación, mermas valoradas y movimientos por sucursal"
        VIEW_COUNT_SHORTAGES -> "Puede ver cada faltante del conteo de pan con su razón, nota y quién contó, y recibe el aviso cuando una noche falta más de Q50"
        VIEW_CUSTOMER_ORDERS -> "Puede ver el listado y detalle de pedidos de clientes (revendedores, encargos especiales, pasteles)"
        CREATE_RESELLER_ORDER -> "Puede crear pedidos para tiendas revendedoras con lista mayorista"
        CREATE_RETAIL_SPECIAL_ORDER -> "Puede crear encargos especiales de cliente final (panes especiales, cantidades grandes)"
        CREATE_CAKE_ORDER -> "Puede crear encargos de pastel con especificaciones de sabor, relleno, decoración y anticipo"
        MANAGE_CUSTOMER_ORDERS -> "Puede confirmar, editar y cancelar pedidos de clientes; consolidarlos en lotes de producción"
        MANAGE_EXTERNAL_CUSTOMERS -> "Puede crear y editar la agenda de clientes externos y revendedores"
        COLLECT_ORDER_PAYMENT -> "Puede registrar anticipos, depósitos y cobros del saldo de un pedido (en POS o directo)"
        SELL_ON_CREDIT -> "Puede cargar una venta del POS a la cuenta de un cliente, institución o colaborador"
        COLLECT_CREDIT_PAYMENT -> "Puede recibir en su caja el pago de una cuenta de crédito"
        GIVE_EMPLOYEE_ADVANCE -> "Puede entregar un adelanto de salario desde su caja; se carga a la cuenta del colaborador"
        MANAGE_CREDIT_ACCOUNTS -> "Puede crear cuentas de crédito, autorizar personas, registrar pagos y ajustes"
        CHARGE_EMPLOYEE_DEBTS -> "Puede cargarle a un colaborador un faltante de caja, una multa o un vale; se le descuenta en planilla"
    }

    val group: String get() = when (this) {
        VIEW_PRODUCTS, EDIT_PRODUCTS,
        VIEW_RECIPES, EDIT_RECIPES -> "Catálogo"
        VIEW_INGREDIENTS, EDIT_INGREDIENTS,
        VIEW_SUPPLIERS, EDIT_SUPPLIERS -> "Insumos"
        VIEW_EXPENSES, ADD_VARIABLE_EXPENSE, ADD_GENERAL_EXPENSE,
        MANAGE_FIXED_BUDGET -> "Gastos"
        RECEIVE_STOCK -> "Compras"
        MANAGE_PURCHASE_PAYMENTS -> "Compras"
        EDIT_PURCHASES -> "Compras"
        DELETE_PURCHASES -> "Compras"
        VIEW_PURCHASE_TOTALS -> "Compras"
        VIEW_ALL_BRANCHES, MANAGE_BRANCHES,
        MANAGE_USERS -> "Administración"
        VIEW_PRODUCTION, SEND_PRODUCTION_ORDER,
        MANAGE_PRODUCTION_LOTS, MANAGE_PRODUCTION_SHIFTS,
        ISSUE_PLANT_MATERIAL, MAKE_PACHES -> "Producción"
        VIEW_PREPARATIONS, EDIT_PREPARATIONS,
        MANAGE_PREPARATION_BATCHES -> "Preparaciones"
        MANAGE_EMPLOYEES, VIEW_EMPLOYEE_SALARY, VIEW_EMPLOYEE_ATTENDANCE, VIEW_EMPLOYEE_DOCUMENTS,
        VIEW_EMPLOYEE_HISTORY, VIEW_EMPLOYEE_CREDIT, VIEW_EMPLOYEE_ACCESS -> "Administración"
        VIEW_ASSETS, EDIT_ASSETS,
        MANAGE_ASSETS, ADD_ASSET_HISTORY -> "Activos Fijos"
        MANAGE_PRICE_LISTS -> "Catálogo"
        DISPATCH_PACK, MANAGE_DELIVERY_RUNS,
        DRIVE_DELIVERY, RECEIVE_DISPATCH,
        MANAGE_FINISHED_STOCK, VIEW_DISPATCH_VALUE, SEND_STOCK_TRANSFER -> "Distribución"
        OPERATE_POS, VIEW_SALES, MANAGE_POS_CONFIG,
        VIEW_SALES_VALUE, VOID_SALE,
        MANAGE_DAILY_CASH_CLOSE, SPOT_CHECK_CASH, VIEW_CASH_AUDIT, WITHDRAW_AT_CLOSE, BANK_DEPOSIT,
        FORGIVE_STAFF_ACCIDENT, MANAGE_PROMOTIONS, GIVE_TASTING_SAMPLES -> "Ventas (POS)"
        COUNT_FINISHED_STOCK, VIEW_BREAD_COUNTS -> "Distribución"
        VIEW_OPERATIONS_REPORT, VIEW_SALES_REPORT,
        VIEW_PRODUCTION_REPORT, VIEW_FINANCIAL_REPORT,
        VIEW_INVENTORY_REPORT, MANAGE_TREASURY, VIEW_COUNT_SHORTAGES -> "Reportes"
        VIEW_CUSTOMER_ORDERS, CREATE_RESELLER_ORDER,
        CREATE_RETAIL_SPECIAL_ORDER, CREATE_CAKE_ORDER,
        MANAGE_CUSTOMER_ORDERS, MANAGE_EXTERNAL_CUSTOMERS,
        COLLECT_ORDER_PAYMENT -> "Pedidos de Clientes"
        SELL_ON_CREDIT, COLLECT_CREDIT_PAYMENT,
        GIVE_EMPLOYEE_ADVANCE, MANAGE_CREDIT_ACCOUNTS, CHARGE_EMPLOYEE_DEBTS -> "Créditos"
    }

    /**
     * Permiso **sensible**: deja ver dinero a alguien que solo necesita contar pan.
     *
     * Se queda fuera del "Habilitar todos" del grupo — hay que marcarlo uno por uno,
     * a propósito. Vive en el mismo grupo que empacar y recibir porque ahí es donde
     * se usa, y por eso habilitar "Distribución" completo se lo llevaba puesto: la
     * encargada quedaba viendo el valor de cada nota sin que nadie lo hubiera
     * decidido. Quitar el permiso de su grupo lo escondería de donde se busca; lo
     * que corresponde es que el atajo no lo incluya.
     */
    val isSensitive: Boolean get() =
        this == VIEW_DISPATCH_VALUE || this == VIEW_SALES_VALUE || this == VIEW_EMPLOYEE_SALARY ||
            // Costos de producto, costo estándar, reparto y resultado por sucursal cuelgan de él.
            this == VIEW_FINANCIAL_REPORT || this == MANAGE_TREASURY ||
            // Perdonar es dar dinero de la empresa: se marca a propósito, no con el atajo del grupo.
            this == FORGIVE_STAFF_ACCIDENT ||
            // Bajar precios también es dar dinero de la empresa.
            this == MANAGE_PROMOTIONS ||
            // Regalar producto sin cuota también: lo decide el dueño, persona por persona.
            this == GIVE_TASTING_SAMPLES ||
            // Muestra quién contó cada faltante: es para el dueño, no para el grupo Reportes entero.
            this == VIEW_COUNT_SHORTAGES ||
            // Cuánto se compra y cuánto se debe a proveedores es información del dueño.
            this == VIEW_PURCHASE_TOTALS
}
