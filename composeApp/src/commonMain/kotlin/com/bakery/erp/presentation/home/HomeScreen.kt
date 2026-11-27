package com.bakery.erp.presentation.home

import com.bakery.erp.ui.BrandTopAppBar

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.layout.ContentScale
import org.jetbrains.compose.resources.painterResource
import bakeryerp.composeapp.generated.resources.Res
import bakeryerp.composeapp.generated.resources.bakeos_logo_light
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Assignment
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.material3.*
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bakery.erp.domain.report.AlertTarget
import com.bakery.erp.domain.report.HomeAlert
import com.bakery.erp.model.Employee
import com.bakery.erp.model.dayGreeting
import kotlin.time.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import com.bakery.erp.model.Permission
import com.bakery.erp.model.User
import com.bakery.erp.model.UserRole
import com.bakery.erp.model.hasPermission
import com.bakery.erp.model.isReadBy
import com.bakery.erp.presentation.auth.AuthViewModel
import com.bakery.erp.presentation.notifications.NotificationViewModel
import com.bakery.erp.presentation.notifications.NotificationsContent
import com.bakery.erp.presentation.reports.canSeeAnyReport
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.platform.LocalFocusManager
import com.bakery.erp.ui.ProductImage
import com.bakery.erp.ui.SkeletonBox
import com.bakery.erp.ui.rememberShimmerBrush
import com.bakery.erp.ui.shareText
import com.bakery.erp.util.fmtMoney
import androidx.compose.runtime.remember
import com.bakery.erp.ui.theme.BrandColors.Primary as PrimaryBlue
import com.bakery.erp.ui.theme.BrandColors.TextSlate as SlateText
import com.bakery.erp.ui.theme.BrandColors

private val CoffeeBrown = Color(0xFF2E4A6E)
private val MutedText   = BrandColors.MutedBlueGray

/**
 * [keywords]: palabras con las que alguien buscaría el módulo sin saber cómo se llama
 * ("fiado" → Créditos, "empleados" → Colaboradores). Sin tildes; la búsqueda las quita igual.
 */
data class ModuleItem(
    val module: HomeModule,
    val subtitle: String,
    val icon: ImageVector,
    val keywords: String = ""
) {
    val title: String get() = module.title
}

/**
 * El color vive en la SECCION, no en el modulo: son 26 fichas y leerlas una por una para
 * encontrar "Compras" no deja formar memoria muscular. Cuatro bloques distinguibles si.
 *
 * Cuatro tonos y no uno por modulo (estilo Odoo): recetas -> produccion -> despacho -> reparto
 * son una sola cadena, y pintarlos de colores distintos afirmaria que no tienen relacion.
 * Ademas el naranja significa "necesita tus ojos" en toda la app; si cada modulo tuviera su
 * hue decorativo, esa senal se pierde. Por eso el color por seccion vive SOLO en este
 * lanzador — dentro de las pantallas el icono sigue diciendo estado.
 */
internal data class ModuleSection(
    val title: String,
    val icon: ImageVector,
    /** Tinte del icono (de la ficha y del encabezado). Nunca color de texto. */
    val iconColor: Color,
    /**
     * Fondo del cuadrito del icono, en pálido. Se probó rellenarlo de color sólido — daba
     * más contraste y el #FF9800 exacto — pero el lanzador entero ganaba demasiado peso
     * visual y perdía sobriedad, que es el registro que se quiere para un ERP.
     */
    val container: Color,
    val modules: List<ModuleItem>
)

internal val ALL_SECTIONS = listOf(
    // Operaciones = donde pasa el dia -> naranja.
    ModuleSection("Operaciones", Icons.Default.Factory, BrandColors.AccentIcon, BrandColors.AccentSoft, listOf(
        ModuleItem(HomeModule.RECETAS,         "Fórmulas y procesos",   Icons.AutoMirrored.Filled.MenuBook,
            "formula masa ingredientes porcentaje harina pasos hornear elaborar"),
        ModuleItem(HomeModule.PEDIDOS,         "Enviar a producción",   Icons.AutoMirrored.Filled.Assignment,
            "orden de produccion pedir pan sucursal encargar planta"),
        ModuleItem(HomeModule.PRODUCCION,      "Lotes por turno",       Icons.Default.Factory,
            "lote hornear panadero amasar turno planta fabricar"),
        ModuleItem(HomeModule.PACHERIA,        "Paches de jueves y sábado", Icons.Default.SoupKitchen,
            "paches tamales pacheras pollo cerdo espinazo papa arroz jueves sabado"),
        ModuleItem(HomeModule.PREPARACIONES,   "Adornos y rellenos",    Icons.Default.Blender,
            "relleno adorno crema betun glaseado esponja"),
        ModuleItem(HomeModule.LOTES_PREPARACION, "Preparar lotes",   Icons.Default.SoupKitchen,
            "preparar relleno crema betun esponja"),
        ModuleItem(HomeModule.ANOTAR_MATERIAL, "Harina de mesa, manteca, limpieza", Icons.Default.Scale,
            "harina de mesa manteca limpieza vale salida material planta saco"),
        ModuleItem(HomeModule.ASISTENCIA, "Marcar entrada y salida",     Icons.Default.Fingerprint,
            "marcar entrada salida reloj kiosko selfie llegada horario"),
        ModuleItem(HomeModule.ANOTAR_GASTO,    "Compras y gastos del día", Icons.Default.Payments,
            "gasto compra rapida pagar caja chica mercado recibo"),
    )),
    // Inventario = el azul de estructura.
    ModuleSection("Inventario", Icons.Default.Inventory, BrandColors.Primary, BrandColors.PrimaryContainer, listOf(
        ModuleItem(HomeModule.INSUMOS,    "Costos y stock",       Icons.Default.Kitchen,
            "ingredientes materia prima harina azucar huevo levadura stock kardex existencias bodega"),
        ModuleItem(HomeModule.COMPRAS,    "Facturas de proveedor",     Icons.Default.ShoppingCart,
            "factura proveedor pagar cuentas por pagar abonos recibir mercaderia"),
        ModuleItem(HomeModule.DESPACHO,   "Empaque de la planta", Icons.Default.AllInbox,
            "empacar enviar pan sucursales canastas notas de despacho"),
        ModuleItem(HomeModule.REPARTO,    "Cómo va el pan del día", Icons.Default.LocalShipping,
            "entregas piloto camion ruta viaje llegada recibir pan"),
        ModuleItem(HomeModule.INVENTARIO_TIENDA, "Stock terminado y mermas", Icons.Default.Inventory,
            "existencias pan terminado stock mostrador merma"),
        ModuleItem(HomeModule.TRASLADOS, "Enviar o pedir a otra sucursal", Icons.Default.SyncAlt,
            "traslados mover enviar pasar pedir solicitar producto insumo otra sucursal transferencia"),
        ModuleItem(HomeModule.CONTEO_PAN, "Cierre de día con merma",   Icons.Default.Checklist,
            "contar sobrante merma cierre inventario fisico"),
        ModuleItem(HomeModule.AUDITORIA_PAN, "Dónde se pierde el pan, por sucursal", Icons.Default.FactCheck,
            "auditoria auditar revisar faltante perdida recorrido pedido empaque reparto conteo sucursal"),
    )),
    // Ventas = el teal que la app ya usa en las categorias del POS.
    ModuleSection("Ventas", Icons.Default.PointOfSale, BrandColors.Teal, BrandColors.TealSoft, listOf(
        ModuleItem(HomeModule.PRODUCTOS,       "Catálogo y precios",   Icons.Default.BakeryDining,
            "pan catalogo precio foto articulo reventa pastel"),
        ModuleItem(HomeModule.LISTAS_PRECIOS, "Canales y mayoreo",  Icons.Default.Sell,
            "precio mayoreo menudeo revendedor tarifa"),
        ModuleItem(HomeModule.PEDIDOS_CLIENTES, "Revendedores y encargos", Icons.Default.ShoppingBag,
            "encargo pastel cumpleanos revendedor anticipo cliente"),
        ModuleItem(HomeModule.REVENDEDORES, "Validar nuevos registros", Icons.Default.Handshake,
            "tiendas clientes externos aprobar registro mayorista"),
        ModuleItem(HomeModule.PUNTO_DE_VENTA,  "Caja y cobro rápido",  Icons.Default.PointOfSale,
            "vender cobrar caja pos ticket factura cajera mostrador"),
        ModuleItem(HomeModule.HISTORIAL_VENTAS, "Transacciones del día", Icons.Default.Receipt,
            "ventas tickets cobros anular venta transacciones"),
        ModuleItem(HomeModule.CUADRE_SORPRESA,     "Auditoría a cajas abiertas", Icons.Default.Policy,
            "arqueo auditoria revisar caja efectivo"),
        ModuleItem(HomeModule.SALIDAS_MOSTRADOR, "Merma, accidentes y regalos", Icons.Default.DeleteSweep,
            "merma accidente regalo botar se cayo quebrado"),
        ModuleItem(HomeModule.OFERTAS, "Productos con precio rebajado", Icons.Default.LocalOffer,
            "oferta descuento rebaja promocion vencer liquidar precio especial"),
        ModuleItem(HomeModule.CREDITOS,            "Cuentas por cobrar y adelantos", Icons.Default.CreditScore,
            "fiado cuentas por cobrar deudas adelanto empleado cobrar"),
        ModuleItem(HomeModule.CUENTAS_EQUIPO,  "Lo que debe cada colaborador", Icons.Default.Groups,
            "deuda colaboradores empleados adelantos credito planilla cuanto debe"),
        ModuleItem(HomeModule.APUNTAR_COLABORADOR, "Multas, vales y faltantes", Icons.Default.PersonAdd,
            "multa penalizacion vale faltante castigo descuento planilla apuntar colaborador empleado"),
        ModuleItem(HomeModule.MI_CUENTA,           "Lo que debo en la tienda", Icons.Default.Savings,
            "mi deuda credito adelanto cuanto debo fiado"),
    )),
    // Administracion = se toca una vez al mes; que se apague es correcto.
    ModuleSection("Administración", Icons.Default.Settings, BrandColors.MutedSlate, BrandColors.Sand, listOf(
        // Antes eran una fila de botones debajo de la gráfica; ese lugar ahora es de los
        // accesos directos de cada persona, y los reportes viven juntos en su propio módulo.
        ModuleItem(HomeModule.REPORTES,             "Ventas, producción y costos", Icons.Default.Assessment,
            "estadisticas graficas ganancias utilidad informe resultados costos"),
        ModuleItem(HomeModule.CUMPLEANOS,           "Los del equipo, mes a mes", Icons.Default.Cake,
            "cumpleanos cumpleaneros nacimiento fiesta celebrar equipo pastel"),
        ModuleItem(HomeModule.CONFIGURACION,        "Código de invitación y entregas", Icons.Default.Settings,
            "ajustes codigo invitacion empresa"),
        ModuleItem(HomeModule.FACTURACION,          "NIT y sucursales que facturan", Icons.AutoMirrored.Filled.ReceiptLong,
            "fel factura electronica sat nit digifact"),
        ModuleItem(HomeModule.BITACORA_CAJAS,    "Aperturas, cierres y fuera de horario", Icons.Default.History,
            "historial aperturas cierres cajas auditoria horario"),
        ModuleItem(HomeModule.PROVEEDORES,          "Gestión externa",      Icons.Default.Business,
            "suplidor distribuidor contacto"),
        ModuleItem(HomeModule.TESORERIA,            "Caja general y bancos", Icons.Default.AccountBalance,
            "banco bac zigi banrural caja general dinero saldo retiro sueldo dueño arqueo efectivo"),
        ModuleItem(HomeModule.CUENTAS_BANCARIAS,    "Bancos y terminales POS", Icons.Default.CreditCard,
            "banco numero de cuenta pos tarjeta comision terminal bac bi banrural zigi visanet"),
        ModuleItem(HomeModule.PLANILLA,             "Pagar quincena o mes", Icons.Default.Payments,
            "planilla nomina pagar sueldos salarios quincena igss colaboradores"),
        ModuleItem(HomeModule.GASTOS,               "Lo gastado del mes",   Icons.Default.AccountBalanceWallet,
            "egresos pagos luz agua salidas de dinero"),
        ModuleItem(HomeModule.COSTOS_FIJOS,         "Renta, luz, internet", Icons.Default.EventRepeat,
            "renta alquiler luz internet presupuesto mensual"),
        ModuleItem(HomeModule.SUCURSALES,           "Gestión de locales",   Icons.Default.Store,
            "tiendas locales direccion"),
        ModuleItem(HomeModule.USUARIOS,             "Accesos y permisos",   Icons.Default.ManageAccounts,
            "cuentas permisos acceso roles login"),
        ModuleItem(HomeModule.COLABORADORES,        "Equipo de trabajo",    Icons.Default.Badge,
            "empleados personal trabajadores planilla nomina salario pin"),
        ModuleItem(HomeModule.PUESTOS, "Perfiles y funciones", Icons.Default.WorkOutline,
            "cargos funciones perfiles"),
        ModuleItem(HomeModule.TURNOS,               "Configurar jornadas",  Icons.Default.Schedule,
            "horarios jornadas manana tarde noche"),
        ModuleItem(HomeModule.ACTIVOS_FIJOS,        "Patrimonio y mantenimiento", Icons.Default.Construction,
            "maquinas horno equipo mantenimiento patrimonio vehiculo"),
        ModuleItem(HomeModule.CAJAS,  "Configurar cajas POS",       Icons.Default.Calculate,
            "caja registradora pos gaveta configurar"),
        ModuleItem(HomeModule.CATEGORIAS_POS,       "Agrupar productos para venta", Icons.Default.Category,
            "botones grupos venta categorias"),
        ModuleItem(HomeModule.EMPAQUES,             "Bolsa y cajas que se cobran", Icons.Default.LocalMall,
            "bolsa caja cobrar empaque"),
        ModuleItem(HomeModule.PAN_EN_PLATILLOS,     "Pan que usa el restaurante", Icons.Default.Restaurant,
            "restaurante cocina comandaya platillo pirujo sandwich"),
        ModuleItem(HomeModule.PAGO_CON_TARJETA,     "Mínimo y recargo",           Icons.Default.CreditCard,
            "tarjeta pos recargo comision visa minimo"),
    ))
)

/** Minúsculas y sin tildes: "producción", "Produccion" y "PRODUCCIÓN" buscan lo mismo. */
internal fun normalizeForSearch(text: String): String = buildString(text.length) {
    text.lowercase().forEach { c ->
        append(
            when (c) {
                'á', 'à', 'ä', 'â' -> 'a'
                'é', 'è', 'ë', 'ê' -> 'e'
                'í', 'ì', 'ï', 'î' -> 'i'
                'ó', 'ò', 'ö', 'ô' -> 'o'
                'ú', 'ù', 'ü', 'û' -> 'u'
                'ñ' -> 'n'
                else -> c
            }
        )
    }
}

/**
 * Cada palabra escrita tiene que aparecer en el nombre, la descripción o las palabras clave
 * del módulo ("pan merma" encuentra Conteo de pan). Null = no coincide; si coincide, el
 * número ordena: primero los que coinciden por nombre, después por descripción o clave.
 */
private fun moduleSearchRank(module: ModuleItem, sectionTitle: String, query: String): Int? {
    val words = normalizeForSearch(query).split(' ', ',')
        .filter { it.isNotBlank() && it !in SEARCH_STOPWORDS }
    if (words.isEmpty()) return null
    val title = normalizeForSearch(module.title)
    val haystack = "$title ${normalizeForSearch(module.subtitle)} ${normalizeForSearch(module.keywords)} " +
        normalizeForSearch(sectionTitle)
    if (!words.all { it in haystack }) return null
    return when {
        title.startsWith(words.first()) -> 0
        words.all { it in title } -> 1
        else -> 2
    }
}

/** "Pedidos de clientes": el "de" no debe hacer que coincida todo. */
private val SEARCH_STOPWORDS = setOf("de", "del", "la", "el", "los", "las", "y", "a", "en", "para", "por", "con", "al")

private fun hasModuleAccess(module: HomeModule, user: User) = with(user) {
    when (module) {
        HomeModule.PRODUCTOS      -> hasPermission(Permission.VIEW_PRODUCTS)
        HomeModule.INSUMOS        -> hasPermission(Permission.VIEW_INGREDIENTS)
        HomeModule.PROVEEDORES    -> hasPermission(Permission.VIEW_SUPPLIERS)
        HomeModule.RECETAS        -> hasPermission(Permission.VIEW_RECIPES)
        HomeModule.COMPRAS        -> hasPermission(Permission.RECEIVE_STOCK)
        HomeModule.INVENTARIO_TIENDA -> hasPermission(Permission.VIEW_PRODUCTS)
        HomeModule.SUCURSALES     -> hasPermission(Permission.VIEW_ALL_BRANCHES) || hasPermission(Permission.MANAGE_BRANCHES)
        HomeModule.GASTOS         -> hasPermission(Permission.VIEW_EXPENSES) || hasPermission(Permission.ADD_VARIABLE_EXPENSE)
        // Los costos fijos los revisa el dueño, no quien anota el gasto del día: son el
        // compromiso mensual del negocio y no cambian de una semana a otra.
        HomeModule.COSTOS_FIJOS   -> hasPermission(Permission.MANAGE_FIXED_BUDGET)
        HomeModule.TESORERIA      -> hasPermission(Permission.MANAGE_TREASURY)
        HomeModule.CUENTAS_BANCARIAS -> hasPermission(Permission.MANAGE_TREASURY)
        HomeModule.PLANILLA       -> hasPermission(Permission.VIEW_EMPLOYEE_SALARY)
        // El acceso directo anota de CAJA GENERAL: no le descuenta a ninguna gaveta. Por eso
        // pide su propio permiso y no el de anotar desde la caja propia — quien cobra tiene
        // que anotar lo suyo desde el Punto de Venta, que es donde el faltante queda
        // explicado al cuadrar.
        HomeModule.ANOTAR_GASTO   -> hasPermission(Permission.ADD_GENERAL_EXPENSE)
        HomeModule.USUARIOS       -> hasPermission(Permission.MANAGE_USERS)
        HomeModule.PEDIDOS        -> hasPermission(Permission.SEND_PRODUCTION_ORDER) || hasPermission(Permission.VIEW_PRODUCTION)
        HomeModule.PRODUCCION     -> hasPermission(Permission.MANAGE_PRODUCTION_LOTS) || hasPermission(Permission.VIEW_PRODUCTION)
        // Solo su permiso: MANAGE_PRODUCTION_LOTS lo tienen también las sucursales que hornean
        // pan (Calvario, Pacajá) y con eso una encargada armó el lote de paches de Bombero.
        HomeModule.PACHERIA       -> hasPermission(Permission.MAKE_PACHES)
        HomeModule.TURNOS         -> hasPermission(Permission.MANAGE_PRODUCTION_SHIFTS)
        HomeModule.PREPARACIONES        -> hasPermission(Permission.VIEW_PREPARATIONS)
        HomeModule.LOTES_PREPARACION -> hasPermission(Permission.MANAGE_PREPARATION_BATCHES)
        // Se ve tanto para el panadero que saca el saco como para el dueño que solo
        // quiere el reporte de cada cuánto lo sacan: son las dos caras del módulo.
        HomeModule.ANOTAR_MATERIAL      -> hasPermission(Permission.ISSUE_PLANT_MATERIAL) ||
                                  hasPermission(Permission.VIEW_INVENTORY_REPORT)
        HomeModule.COLABORADORES           -> hasPermission(Permission.MANAGE_EMPLOYEES)
        // Todo el personal marca su entrada; quien administra colaboradores marca a cualquiera.
        HomeModule.ASISTENCIA         -> true
        HomeModule.PUESTOS -> hasPermission(Permission.MANAGE_EMPLOYEES)
        HomeModule.ACTIVOS_FIJOS  -> hasPermission(Permission.VIEW_ASSETS) ||
                            hasPermission(Permission.EDIT_ASSETS) ||
                            hasPermission(Permission.MANAGE_ASSETS)
        HomeModule.LISTAS_PRECIOS -> hasPermission(Permission.MANAGE_PRICE_LISTS)
        // Despacho es solo de la planta: empacar. Lo que antes eran sus pestañas
        // (listas, en tránsito, por contar, recibidas) es ahora el tablero de Reparto,
        // que es donde la sucursal firma la llegada y cuenta.
        HomeModule.DESPACHO          -> hasPermission(Permission.DISPATCH_PACK)
        HomeModule.REPARTO           -> hasPermission(Permission.MANAGE_DELIVERY_RUNS) ||
                               hasPermission(Permission.DRIVE_DELIVERY) ||
                               hasPermission(Permission.RECEIVE_DISPATCH) ||
                               hasPermission(Permission.VIEW_PRODUCTION)
        HomeModule.PUNTO_DE_VENTA    -> hasPermission(Permission.OPERATE_POS)
        HomeModule.HISTORIAL_VENTAS -> hasPermission(Permission.VIEW_SALES)
        HomeModule.CAJAS -> hasPermission(Permission.MANAGE_POS_CONFIG)
        HomeModule.CATEGORIAS_POS    -> hasPermission(Permission.MANAGE_POS_CONFIG)
        HomeModule.EMPAQUES          -> hasPermission(Permission.MANAGE_POS_CONFIG)
        HomeModule.PAN_EN_PLATILLOS  -> hasPermission(Permission.MANAGE_POS_CONFIG)
        HomeModule.PAGO_CON_TARJETA  -> hasPermission(Permission.MANAGE_POS_CONFIG)
        HomeModule.CUADRE_SORPRESA   -> hasPermission(Permission.SPOT_CHECK_CASH)
        HomeModule.CONTEO_PAN     -> hasPermission(Permission.COUNT_FINISHED_STOCK) ||
                               hasPermission(Permission.VIEW_BREAD_COUNTS)
        HomeModule.PEDIDOS_CLIENTES -> hasPermission(Permission.VIEW_CUSTOMER_ORDERS) ||
                                 hasPermission(Permission.CREATE_RESELLER_ORDER) ||
                                 hasPermission(Permission.CREATE_RETAIL_SPECIAL_ORDER) ||
                                 hasPermission(Permission.CREATE_CAKE_ORDER) ||
                                 hasPermission(Permission.MANAGE_CUSTOMER_ORDERS)
        HomeModule.CONFIGURACION       -> hasPermission(Permission.MANAGE_USERS)
        HomeModule.FACTURACION         -> role == UserRole.OWNER
        HomeModule.BITACORA_CAJAS   -> hasPermission(Permission.VIEW_CASH_AUDIT)
        HomeModule.TRASLADOS -> hasPermission(Permission.SEND_STOCK_TRANSFER) ||
                       hasPermission(Permission.RECEIVE_DISPATCH) ||
                       hasPermission(Permission.MANAGE_FINISHED_STOCK)
        HomeModule.SALIDAS_MOSTRADOR -> hasPermission(Permission.VIEW_CASH_AUDIT) ||
                                   hasPermission(Permission.FORGIVE_STAFF_ACCIDENT) ||
                                   hasPermission(Permission.MANAGE_FINISHED_STOCK)
        HomeModule.REVENDEDORES -> hasPermission(Permission.MANAGE_EXTERNAL_CUSTOMERS)
        HomeModule.OFERTAS -> hasPermission(Permission.MANAGE_PROMOTIONS)
        HomeModule.CREDITOS          -> hasPermission(Permission.MANAGE_CREDIT_ACCOUNTS)
        HomeModule.CUENTAS_EQUIPO -> role == UserRole.OWNER
        HomeModule.APUNTAR_COLABORADOR -> hasPermission(Permission.CHARGE_EMPLOYEE_DEBTS) ||
            hasPermission(Permission.MANAGE_CREDIT_ACCOUNTS)
        // Cada colaborador ve solo la suya. El dueño no tiene ficha: ve todas en la de arriba.
        HomeModule.MI_CUENTA         -> role != UserRole.OWNER
        HomeModule.REPORTES          -> canSeeAnyReport()
        // Dice quién estaba en cada paso: el mismo permiso que los faltantes del conteo.
        HomeModule.AUDITORIA_PAN     -> hasPermission(Permission.VIEW_COUNT_SHORTAGES)
        HomeModule.CUMPLEANOS -> true
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun HomeScreen(
    onNavigateToProducts: () -> Unit,
    onNavigateToIngredients: () -> Unit,
    onNavigateToSuppliers: () -> Unit,
    onNavigateToRecipes: () -> Unit,
    onNavigateToBranches: () -> Unit,
    onNavigateToExpenses: () -> Unit,
    onNavigateToFixedBudget: () -> Unit,
    onNavigateToTreasury: () -> Unit,
    onNavigateToBankAccounts: () -> Unit,
    onNavigateToPayrollRun: () -> Unit = {},
    onNavigateToQuickPurchase: () -> Unit,
    onNavigateToPlantIssues: () -> Unit,
    onNavigateToUsers: () -> Unit,
    onNavigateToPurchases: () -> Unit,
    onNavigateToProductionOrders: () -> Unit = {},
    onNavigateToProductionLots: () -> Unit = {},
    onNavigateToPacheria: () -> Unit = {},
    /** La empresa tiene pachería (Ajustes → Producción): sin eso el módulo no aparece. */
    usesPacheria: Boolean = false,
    onNavigateToProductionShifts: () -> Unit = {},
    onNavigateToEmployees: () -> Unit = {},
    onNavigateToShiftClockIn: () -> Unit = {},
    onNavigateToJobPositions: () -> Unit = {},
    onNavigateToPreparations: () -> Unit = {},
    onNavigateToPreparationBatches: () -> Unit = {},
    onNavigateToAssets: () -> Unit = {},
    onNavigateToPriceLists: () -> Unit = {},
    onNavigateToDispatch: () -> Unit = {},
    onNavigateToDelivery: () -> Unit = {},
    onNavigateToFinishedStock: () -> Unit = {},
    onNavigateToPOS: () -> Unit = {},
    onNavigateToSalesHistory: () -> Unit = {},
    onNavigateToCashRegisterAdmin: () -> Unit = {},
    onNavigateToQuickGroupAdmin: () -> Unit = {},
    onNavigateToPackagingAdmin: () -> Unit = {},
    onNavigateToRestaurantDishBread: () -> Unit = {},
    onNavigateToCardRules: () -> Unit = {},
    onNavigateToCredit: () -> Unit = {},
    onNavigateToTeamCredit: () -> Unit = {},
    onNavigateToEmployeeCharge: () -> Unit = {},
    onNavigateToMyCredit: () -> Unit = {},
    onNavigateToBreadCount: () -> Unit = {},
    onNavigateToSpotCashCheck: () -> Unit = {},
    onNavigateToSalesReport: () -> Unit = {},
    onNavigateToReports: () -> Unit = {},
    onNavigateToBreadAudit: () -> Unit = {},
    onNavigateToBirthdays: () -> Unit = {},
    /** (employeeId, nombre nuevo): la persona del equipo corrigió su nombre en su perfil. */
    onOperatorRenamed: (String, String) -> Unit = { _, _ -> },
    onNavigateToCustomerOrders: () -> Unit = {},
    onNavigateToOrganizationSettings: () -> Unit = {},
    onNavigateToFelSetup: () -> Unit = {},
    onNavigateToCashAudit: () -> Unit = {},
    onNavigateToCounterRemovals: () -> Unit = {},
    onNavigateToPromotions: () -> Unit = {},
    onNavigateToStockTransfers: () -> Unit = {},
    onNavigateToResellerApproval: () -> Unit = {},
    onNavigateToNotificationTarget: (targetScreen: String, targetId: String) -> Unit = { _, _ -> },
    viewModel: AuthViewModel,
    homeViewModel: HomeViewModel,
    /** Felicitar a los cumpleañeros de hoy desde la tarjeta. */
    birthdayGreetingViewModel: BirthdayGreetingViewModel? = null,
    notificationViewModel: NotificationViewModel
) {
    val state by viewModel.uiState.collectAsState()
    val homeState by homeViewModel.uiState.collectAsState()
    val notificationState by notificationViewModel.uiState.collectAsState()
    val user = state.user
    // Pestaña del Home. rememberSaveable: al volver de un módulo se cae en la misma pestaña.
    var homeTab by rememberSaveable { mutableStateOf(HomeTab.INICIO.name) }
    var scrollToTopRequest by remember { mutableStateOf(0) }
    var showInviteCodeDialog by remember { mutableStateOf(false) }
    var showProfile by remember { mutableStateOf(false) }
    var showBirthdays by remember { mutableStateOf(false) }
    var showShortcutEditor by remember { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    val focusManager = LocalFocusManager.current

    // En un equipo de sucursal el Home ya está compuesto debajo de la pantalla de PIN y el
    // id es el de la cuenta: con solo `user?.id` de llave se quedaba con lo cargado SIN
    // persona (cero permisos, sin gráficas) aunque luego entrara alguien con su PIN.
    LaunchedEffect(user?.id, user?.operatorEmployeeId, user?.permissions) {
        user?.let { homeViewModel.ensureLoadedFor(it) }
    }
    // La campana se suscribe desde Home porque es la pantalla que siempre está
    // en el backstack: así el badge sigue vivo aunque el usuario ande en otro
    // módulo y vuelva.
    // Los avisos se filtran por los permisos de quien está usando el equipo: con solo el id
    // de llave, en un equipo de sucursal se quedaba el filtro de antes del PIN (cero
    // permisos) o el de la persona anterior.
    LaunchedEffect(user?.id, user?.orgId, user?.operatorEmployeeId, user?.permissions, user?.branchIds) {
        val u = user ?: return@LaunchedEffect
        notificationViewModel.observe(u.orgId, u)
    }
    // El token del teléfono es de la cuenta, no de la persona: basta con registrarlo una vez.
    LaunchedEffect(user?.id, user?.orgId) {
        val u = user ?: return@LaunchedEffect
        notificationViewModel.registerCurrentDevice(u.orgId, u.id)
    }

    if (showInviteCodeDialog) {
        InviteCodeDialog(
            code = state.inviteCode,
            onDismiss = { showInviteCodeDialog = false }
        )
    }

    fun navigateTo(module: HomeModule) {
        when (module) {
            HomeModule.PRODUCTOS      -> onNavigateToProducts()
            HomeModule.INSUMOS        -> onNavigateToIngredients()
            HomeModule.PROVEEDORES    -> onNavigateToSuppliers()
            HomeModule.RECETAS        -> onNavigateToRecipes()
            HomeModule.COMPRAS        -> onNavigateToPurchases()
            HomeModule.SUCURSALES     -> onNavigateToBranches()
            HomeModule.GASTOS         -> onNavigateToExpenses()
            HomeModule.COSTOS_FIJOS   -> onNavigateToFixedBudget()
            HomeModule.TESORERIA      -> onNavigateToTreasury()
            HomeModule.CUENTAS_BANCARIAS -> onNavigateToBankAccounts()
            HomeModule.PLANILLA       -> onNavigateToPayrollRun()
            HomeModule.ANOTAR_GASTO   -> onNavigateToQuickPurchase()
            HomeModule.USUARIOS       -> onNavigateToUsers()
            HomeModule.PEDIDOS        -> onNavigateToProductionOrders()
            HomeModule.PRODUCCION     -> onNavigateToProductionLots()
            HomeModule.PACHERIA       -> onNavigateToPacheria()
            HomeModule.TURNOS          -> onNavigateToProductionShifts()
            HomeModule.PREPARACIONES        -> onNavigateToPreparations()
            HomeModule.LOTES_PREPARACION -> onNavigateToPreparationBatches()
            HomeModule.ANOTAR_MATERIAL      -> onNavigateToPlantIssues()
            HomeModule.COLABORADORES           -> onNavigateToEmployees()
            HomeModule.ASISTENCIA         -> onNavigateToShiftClockIn()
            HomeModule.PUESTOS -> onNavigateToJobPositions()
            HomeModule.ACTIVOS_FIJOS           -> onNavigateToAssets()
            HomeModule.LISTAS_PRECIOS       -> onNavigateToPriceLists()
            HomeModule.DESPACHO                -> onNavigateToDispatch()
            HomeModule.REPARTO                 -> onNavigateToDelivery()
            HomeModule.INVENTARIO_TIENDA       -> onNavigateToFinishedStock()
            HomeModule.PUNTO_DE_VENTA          -> onNavigateToPOS()
            HomeModule.HISTORIAL_VENTAS     -> onNavigateToSalesHistory()
            HomeModule.CAJAS     -> onNavigateToCashRegisterAdmin()
            HomeModule.CATEGORIAS_POS          -> onNavigateToQuickGroupAdmin()
            HomeModule.EMPAQUES                -> onNavigateToPackagingAdmin()
            HomeModule.PAN_EN_PLATILLOS        -> onNavigateToRestaurantDishBread()
            HomeModule.PAGO_CON_TARJETA        -> onNavigateToCardRules()
            HomeModule.CONTEO_PAN           -> onNavigateToBreadCount()
            HomeModule.CUADRE_SORPRESA         -> onNavigateToSpotCashCheck()
            HomeModule.PEDIDOS_CLIENTES     -> onNavigateToCustomerOrders()
            HomeModule.CONFIGURACION           -> onNavigateToOrganizationSettings()
            HomeModule.FACTURACION             -> onNavigateToFelSetup()
            HomeModule.BITACORA_CAJAS       -> onNavigateToCashAudit()
            HomeModule.SALIDAS_MOSTRADOR   -> onNavigateToCounterRemovals()
            HomeModule.OFERTAS                 -> onNavigateToPromotions()
            HomeModule.TRASLADOS -> onNavigateToStockTransfers()
            HomeModule.REVENDEDORES    -> onNavigateToResellerApproval()
            HomeModule.CREDITOS                -> onNavigateToCredit()
            HomeModule.CUENTAS_EQUIPO      -> onNavigateToTeamCredit()
            HomeModule.APUNTAR_COLABORADOR -> onNavigateToEmployeeCharge()
            HomeModule.MI_CUENTA               -> onNavigateToMyCredit()
            HomeModule.REPORTES                -> onNavigateToReports()
            HomeModule.AUDITORIA_PAN           -> onNavigateToBreadAudit()
            HomeModule.CUMPLEANOS              -> onNavigateToBirthdays()
        }
    }
    // Accesos directos y pendientes llegan por título (así se guardan): se traducen al módulo.
    fun navigate(title: String) {
        HomeModule.fromTitle(title)?.let { navigateTo(it) }
    }

    val visibleSections = remember(user, usesPacheria) {
        if (user == null) emptyList()
        else ALL_SECTIONS.mapNotNull { section ->
            val visible = section.modules.filter {
                hasModuleAccess(it.module, user) && (it.module != HomeModule.PACHERIA || usesPacheria)
            }
            if (visible.isNotEmpty()) section.copy(modules = visible) else null
        }
    }
    val isSearching = searchQuery.isNotBlank()
    // Mientras se busca, el lanzador se reduce a lo que coincide, en sus mismas secciones
    // (así el color sigue diciendo de dónde es cada módulo).
    val searchSections = remember(visibleSections, searchQuery) {
        if (!isSearching) emptyList()
        else visibleSections.mapNotNull { section ->
            val hits = section.modules
                .mapNotNull { m -> moduleSearchRank(m, section.title, searchQuery)?.let { m to it } }
                .sortedBy { it.second }
                .map { it.first }
            if (hits.isNotEmpty()) section.copy(modules = hits) else null
        }
    }
    val showDashboard = user?.hasPermission(Permission.VIEW_OPERATIONS_REPORT) == true
    // Los accesos directos solo pueden ser módulos que la persona ve hoy en el lanzador:
    // si le quitan un permiso, el acceso guardado deja de pintarse sin tocar lo guardado.
    val visibleTitles = remember(visibleSections) {
        visibleSections.flatMap { sec -> sec.modules.map { it.title } }.toSet()
    }
    val shortcutItems = remember(homeState.shortcuts, visibleTitles) {
        homeState.shortcuts.filter { it in visibleTitles }.mapNotNull { title -> shortcutFor(title) }
    }
    val avatarUrl = homeState.profileEmployee?.photoUrl?.takeIf { it.isNotBlank() }
        ?: state.operator?.photoUrl?.takeIf { it.isNotBlank() }
        ?: user?.photoUrl?.takeIf { it.isNotBlank() }

    if (showProfile && user != null) {
        ProfileDialog(
            user = user,
            orgName = state.orgName,
            employee = homeState.profileEmployee,
            photoUrl = avatarUrl,
            isSaving = homeState.isSavingProfile,
            error = homeState.profileError,
            savedVersion = homeState.profileSavedVersion,
            onSave = { name, phone, phoneAux, email ->
                val employeeId = homeState.profileEmployee?.id.orEmpty()
                homeViewModel.saveProfile(name, phone, phoneAux, email) { saved ->
                    onOperatorRenamed(employeeId, saved)
                }
            },
            onDismiss = { showProfile = false; homeViewModel.clearProfileError() }
        )
    }

    if (showShortcutEditor) {
        ShortcutEditorDialog(
            sections = visibleSections,
            selected = homeState.shortcuts.filter { it in visibleTitles },
            onSave = { homeViewModel.saveShortcuts(it); showShortcutEditor = false },
            onDismiss = { showShortcutEditor = false }
        )
    }

    val homeListState = rememberLazyListState()
    homeState.birthdays?.let { b ->
        if (showBirthdays) BirthdaysMonthDialog(
            b,
            onDismiss = { showBirthdays = false },
            onOpenYear = { showBirthdays = false; onNavigateToBirthdays() }
        )
    }
    // Cada pestaña guarda su propio scroll: al volver de Módulos, Inicio sigue donde iba.
    val modulesListState = rememberLazyListState()
    val meListState = rememberLazyListState()
    val tab = HomeTab.entries.firstOrNull { it.name == homeTab } ?: HomeTab.INICIO
    // Atrás desde otra pestaña regresa a Inicio en vez de cerrar la app.
    BackHandler(enabled = tab != HomeTab.INICIO) { homeTab = HomeTab.INICIO.name }

    Scaffold(
        containerColor = BrandColors.Ivory,
        topBar = {
            BrandTopAppBar(
                title = {
                    // Variante invertida del wordmark: el azul va en blanco para resaltar sobre el
                    // header azul, pero el naranja del croissant se conserva. Un ColorFilter.tint
                    // sobre el logo normal teñía TODO de blanco y se perdía ese acento.
                    Image(
                        painter = painterResource(Res.drawable.bakeos_logo_light),
                        contentDescription = "BakeOS",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.height(32.dp)
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = PrimaryBlue)
            )
        },
        bottomBar = {
            HomeBottomBar(
                selected = tab,
                unreadCount = notificationState.unreadCount,
                onSelect = { picked ->
                    focusManager.clearFocus()
                    // Tocar la pestaña en la que ya se está sube al principio, como en cualquier app.
                    if (picked == tab) scrollToTopRequest++
                    homeTab = picked.name
                }
            )
        }
    ) { padding ->
        LaunchedEffect(scrollToTopRequest) {
            if (scrollToTopRequest == 0) return@LaunchedEffect
            when (tab) {
                HomeTab.INICIO  -> homeListState.animateScrollToItem(0)
                HomeTab.MODULOS -> modulesListState.animateScrollToItem(0)
                HomeTab.YO      -> meListState.animateScrollToItem(0)
                HomeTab.AVISOS  -> Unit
            }
        }
        AnimatedContent(
            targetState = tab,
            transitionSpec = { homeTabTransition() },
            label = "homeTab"
        ) { current ->
        when (current) {
            HomeTab.INICIO -> {
                // Deslizar hacia abajo desde arriba vuelve a pedir todo: alertas, gráficas,
                // pendientes y cumpleaños. Sin esto el Home se quedaba con lo de la mañana.
                PullToRefreshBox(
                    isRefreshing = homeState.isRefreshing,
                    onRefresh = { user?.let { homeViewModel.pullToRefresh(it) } },
                    modifier = Modifier.fillMaxSize().padding(padding)
                ) {
                    LazyColumn(
                        state = homeListState,
                        modifier = Modifier.fillMaxSize(),
                        // Arriba poco aire: el saludo, los accesos y las gráficas tienen que caber en la
                        // primera pantalla y que se asome lo de abajo (pendientes, avisos).
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 20.dp)
                    ) {
                        item {
                            // Al reiniciar la app el usuario tarda un instante: en vez de "Hola, Usuario"
                            // va el esqueleto con la misma forma.
                            if (user == null) GreetingSkeleton()
                            else GreetingHeader(
                                user = user,
                                orgName = state.orgName,
                                positionTitle = homeState.profileEmployee?.positionTitle.orEmpty(),
                                photoUrl = avatarUrl,
                                onAvatarClick = { showProfile = true }
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                UpdatedAgo(
                                    lastUpdatedAt = homeState.lastUpdatedAt,
                                    refreshing = homeState.isRefreshing,
                                    onRefresh = { user?.let { homeViewModel.pullToRefresh(it) } }
                                )
                            }
                            Spacer(Modifier.height(2.dp))
                            state.operator?.let { op ->
                                OperatorBar(
                                    name = op.name,
                                    device = state.accountUser?.displayName.orEmpty(),
                                    onSwitch = viewModel::lockOperator
                                )
                                Spacer(Modifier.height(8.dp))
                            }
                        }
                        // Los accesos van primero y en chico: es lo que la persona viene a tocar, y
                        // así las gráficas todavía caben en la primera pantalla.
                        // Hasta saber de quién son, no se pinta nada: si no, al cambiar de persona en
                        // el equipo se verían un instante los accesos de la anterior.
                        // Mientras tanto va el esqueleto de los accesos (mismo alto, nada salta al llegar).
                        if (!homeState.shortcutsLoaded || user == null) {
                            item(key = "shortcuts_skeleton") {
                                ShortcutsSkeleton()
                                Spacer(Modifier.height(8.dp))
                            }
                        } else if (visibleTitles.isNotEmpty()) {
                            item(key = "shortcuts") {
                                ShortcutsSection(
                                    items = shortcutItems,
                                    onEdit = { showShortcutEditor = true },
                                    onOpen = { navigate(it) }
                                )
                                Spacer(Modifier.height(8.dp))
                            }
                        }
                        // Sin usuario todavía no se sabe si verá gráficas: se pinta su esqueleto para
                        // que la primera pantalla tenga forma; si no le tocan, desaparece al saberlo.
                        // Con usuario, el esqueleto también cubre el instante antes de que arranque
                        // la carga (dashboardLoading todavía en false y nada cargado aún).
                        if (showDashboard || user == null) {
                            item(key = "dashboard") {
                                HomeDashboardSection(
                                    dashboard = homeState.dashboard,
                                    loading = user == null || homeState.dashboardLoading ||
                                        (homeState.dashboard == null && homeState.lastUpdatedAt == 0L),
                                    onSelectPeriod = homeViewModel::selectDashboardPeriod,
                                    onOpenSalesReport = onNavigateToSalesReport.takeIf {
                                        user?.hasPermission(Permission.VIEW_SALES_REPORT) == true
                                    },
                                    isHomeScrolling = { homeListState.isScrollInProgress }
                                )
                                Spacer(Modifier.height(16.dp))
                            }
                        }
                        // Mientras llega la primera carga, lo de abajo (pendientes, avisos, cumpleaños)
                        // también tiene su esqueleto: así se ve desde el inicio que hay más que bajar.
                        val belowLoading = user == null || (
                            homeState.lastUpdatedAt == 0L && homeState.error == null &&
                                homeState.pendingTasks.isEmpty() && homeState.alerts.isEmpty() &&
                                homeState.birthdays == null
                            )
                        if (belowLoading) {
                            item(key = "below_skeleton") {
                                BelowSectionSkeleton()
                                Spacer(Modifier.height(16.dp))
                            }
                        }
                        if (homeState.pendingTasks.isNotEmpty()) {
                            item(key = "pending") {
                                PendingTasksSection(
                                    tasks = homeState.pendingTasks,
                                    canOpen = { title -> visibleTitles.contains(title) },
                                    onOpen = { navigate(it) }
                                )
                                Spacer(Modifier.height(16.dp))
                            }
                        }
                        if (homeState.alerts.isNotEmpty()) {
                            item(key = "alerts") {
                                AlertsBanner(
                                    alerts = homeState.alerts,
                                    onAlertClick = { alert -> navigateAlert(alert, ::navigateTo) }
                                )
                                Spacer(Modifier.height(16.dp))
                            }
                        }
                        if (homeState.birthdays != null) {
                            item(key = "birthdays") {
                                val greetState = birthdayGreetingViewModel?.uiState?.collectAsState()?.value
                                val me = greetState?.me
                                BirthdaysCard(
                                    homeState.birthdays,
                                    onOpenMonth = { showBirthdays = true },
                                    onOpenYear = onNavigateToBirthdays,
                                    greetable = if (me == null) emptyList() else homeState.birthdays?.thisWeek.orEmpty()
                                        .filter { it.daysFromToday == 0 && it.employeeId != me.employeeId && it.employeeId !in greetState.greetedIds },
                                    onGreet = { birthdayGreetingViewModel?.send(it) }
                                )
                            }
                        }
                        item { Spacer(Modifier.height(16.dp)) }
                    }
                }
            }

            HomeTab.MODULOS -> LazyColumn(
                state = modulesListState,
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 20.dp)
            ) {
                if (visibleSections.isNotEmpty()) {
                    item(key = "search") {
                        ModuleSearchBar(
                            query = searchQuery,
                            onQueryChange = { searchQuery = it },
                            onDone = { focusManager.clearFocus() }
                        )
                        Spacer(Modifier.height(16.dp))
                    }
                }
                if (isSearching && searchSections.isEmpty()) {
                    item(key = "search_empty") {
                        Text(
                            "Ningún módulo coincide con \"${searchQuery.trim()}\". Prueba con otra palabra, " +
                                "por ejemplo lo que quieres hacer: \"vender\", \"fiado\", \"horno\".",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MutedText,
                            modifier = Modifier.padding(vertical = 12.dp)
                        )
                    }
                }
                // Mientras se busca, el lanzador se reduce a lo que coincide, en sus mismas
                // secciones (así el color sigue diciendo de dónde es cada módulo).
                (if (isSearching) searchSections else visibleSections).forEach { section ->
                    item(key = "hdr_${section.title}") {
                        SectionHeader(section)
                        Spacer(Modifier.height(12.dp))
                    }
                    item(key = "grid_${section.title}") {
                        ResponsiveGrid(
                            items = section.modules,
                            onClick = {
                                focusManager.clearFocus()
                                if (isSearching) searchQuery = ""
                                navigateTo(it.module)
                            }
                        ) { module, modifier, onClick ->
                            ModuleCard(
                                module = module,
                                iconTint = section.iconColor,
                                iconBg = section.container,
                                modifier = modifier,
                                onClick = onClick
                            )
                        }
                        Spacer(Modifier.height(28.dp))
                    }
                }
            }

            HomeTab.AVISOS -> Box(Modifier.fillMaxSize().padding(padding).padding(top = 16.dp)) {
                if (user != null) {
                    // Abrir la bandeja = visto: el número del botón se limpia (antes solo bajaba al
                    // tocar cada aviso, y con 10+ parecía que nunca se habían visto). Lo que llegó
                    // sin ver se sigue resaltando mientras la persona está en la pestaña.
                    val seenThisVisit = remember(user.id) { mutableStateListOf<String>() }
                    LaunchedEffect(user.id, notificationState.notifications) {
                        val unread = notificationState.notifications
                            .filter { !it.isReadBy(user.id) }
                            .map { it.id }
                            .filter { it !in seenThisVisit }
                        seenThisVisit += unread
                        notificationViewModel.markAllAsRead(user.orgId, user.id)
                    }
                    NotificationsContent(
                        notifications = notificationState.notifications,
                        currentUserId = user.id,
                        onMarkAllRead = { notificationViewModel.markAllAsRead(user.orgId, user.id) },
                        isUnread = { it.id in seenThisVisit },
                        showMarkAllRead = false,
                        onOpen = { notification ->
                            notificationViewModel.markAsRead(user.orgId, notification.id, user.id)
                            onNavigateToNotificationTarget(notification.targetScreen, notification.targetId)
                        },
                        listModifier = Modifier.fillMaxSize()
                    )
                }
            }

            HomeTab.YO -> LazyColumn(
                state = meListState,
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item(key = "me_card") {
                    MeCard(
                        user = user,
                        orgName = state.orgName,
                        positionTitle = homeState.profileEmployee?.positionTitle.orEmpty(),
                        photoUrl = avatarUrl,
                        onOpen = { showProfile = true }
                    )
                }
                state.operator?.let { op ->
                    item(key = "me_operator") {
                        OperatorBar(
                            name = op.name,
                            device = state.accountUser?.displayName.orEmpty(),
                            onSwitch = viewModel::lockOperator
                        )
                    }
                }
                item(key = "me_actions") {
                    MeActionsCard(
                        buildList {
                            add(MeAction("Mi perfil", Icons.Default.Person) { showProfile = true })
                            if (HomeModule.MI_CUENTA.title in visibleTitles) {
                                add(MeAction("Mi cuenta en la tienda", Icons.Default.Savings) { navigateTo(HomeModule.MI_CUENTA) })
                            }
                            add(MeAction("Marcar asistencia", Icons.Default.Fingerprint) { navigateTo(HomeModule.ASISTENCIA) })
                            add(MeAction("Cumpleaños del equipo", Icons.Default.Cake) { onNavigateToBirthdays() })
                            add(MeAction("Editar mis accesos directos", Icons.Default.Star) { showShortcutEditor = true })
                            add(MeAction("Compartir código de la panadería", Icons.Default.Share) { showInviteCodeDialog = true })
                        }
                    )
                }
                item(key = "me_logout") {
                    MeActionsCard(
                        listOf(
                            MeAction(
                                "Cerrar sesión",
                                Icons.AutoMirrored.Filled.ExitToApp,
                                tint = BrandColors.Danger
                            ) { viewModel.signOut() }
                        )
                    )
                }
            }
        }
        }
    }
}

/**
 * Cambio de pestaña: la nueva entra deslizándose desde el lado del botón tocado (a la derecha
 * si está más a la derecha en la barra) mientras aparece, y la anterior se va un poco hacia el
 * otro lado desvaneciéndose y encogiéndose apenas. Desplazamiento corto (1/6 del ancho) para
 * que se sienta ágil, no como cambio de pantalla completa.
 */
private fun AnimatedContentTransitionScope<HomeTab>.homeTabTransition(): ContentTransform {
    val dir = if (targetState.ordinal > initialState.ordinal) 1 else -1
    val enter = slideInHorizontally(
        animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)
    ) { width -> dir * width / 6 } +
        fadeIn(tween(durationMillis = 260, delayMillis = 60, easing = LinearOutSlowInEasing)) +
        scaleIn(tween(320, easing = FastOutSlowInEasing), initialScale = 0.97f)
    val exit = slideOutHorizontally(
        animationSpec = tween(220, easing = FastOutSlowInEasing)
    ) { width -> -dir * width / 10 } +
        fadeOut(tween(160)) +
        scaleOut(tween(220), targetScale = 0.97f)
    return (enter togetherWith exit).using(SizeTransform(clip = false))
}

/** Las 4 partes del Home. Va por nombre en rememberSaveable para sobrevivir al ir y volver. */
private enum class HomeTab(val label: String, val icon: ImageVector, val iconSelected: ImageVector) {
    INICIO("Inicio", Icons.Outlined.Home, Icons.Default.Home),
    MODULOS("Módulos", Icons.Outlined.GridView, Icons.Default.GridView),
    AVISOS("Avisos", Icons.Outlined.Notifications, Icons.Default.Notifications),
    YO("Yo", Icons.Outlined.Person, Icons.Default.Person)
}

/**
 * Barra inferior SOLO del Home: al entrar a un módulo desaparece, así no le quita alto al POS
 * ni choca con las barras fijas de los formularios. Los mismos 4 botones para todos: lo que
 * cambia por permisos es lo que hay dentro de cada pestaña, no la barra.
 */
@Composable
private fun HomeBottomBar(selected: HomeTab, unreadCount: Int, onSelect: (HomeTab) -> Unit) {
    NavigationBar(containerColor = Color.White, tonalElevation = 0.dp) {
        HomeTab.entries.forEach { t ->
            val isSelected = t == selected
            NavigationBarItem(
                selected = isSelected,
                onClick = { onSelect(t) },
                icon = {
                    // Al escogerla, el ícono da un pequeño rebote (se encoge y vuelve con resorte).
                    val bounce = remember { Animatable(1f) }
                    var wasSelected by remember { mutableStateOf(isSelected) }
                    LaunchedEffect(isSelected) {
                        if (isSelected && !wasSelected) {
                            bounce.snapTo(0.72f)
                            bounce.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium))
                        }
                        wasSelected = isSelected
                    }
                    val icon = if (isSelected) t.iconSelected else t.icon
                    if (t == HomeTab.AVISOS && unreadCount > 0) {
                        BadgedBox(badge = {
                            Badge(containerColor = BrandColors.Accent, contentColor = BrandColors.OnAccent) {
                                Text(if (unreadCount > 9) "9+" else "$unreadCount", fontWeight = FontWeight.Bold)
                            }
                        }) { Icon(icon, contentDescription = t.label, modifier = Modifier.graphicsLayer { scaleX = bounce.value; scaleY = bounce.value }) }
                    } else {
                        Icon(icon, contentDescription = t.label, modifier = Modifier.graphicsLayer { scaleX = bounce.value; scaleY = bounce.value })
                    }
                },
                label = {
                    Text(t.label, fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium)
                },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = PrimaryBlue,
                    selectedTextColor = PrimaryBlue,
                    indicatorColor = BrandColors.PrimaryContainer,
                    unselectedIconColor = MutedText,
                    unselectedTextColor = MutedText
                )
            )
        }
    }
}

/** Encabezado de la pestaña Yo: quién es, y al tocarlo abre su perfil para corregir sus datos. */
@Composable
private fun MeCard(
    user: User?,
    orgName: String?,
    positionTitle: String,
    photoUrl: String?,
    onOpen: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = BorderStroke(1.dp, Color(0xFFEDE7E1))
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(name = user?.displayName.orEmpty(), photoUrl = photoUrl, size = 60)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    user?.displayName?.ifBlank { null } ?: "Usuario",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = SlateText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val label = positionTitle.ifBlank { roleLabel(user?.role ?: UserRole.EMPLOYEE) }
                Text(
                    if (!orgName.isNullOrBlank()) "$label · $orgName" else label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MutedText
                )
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MutedText)
        }
    }
}

private class MeAction(
    val title: String,
    val icon: ImageVector,
    val tint: Color = PrimaryBlue,
    val onClick: () -> Unit
)

@Composable
private fun MeActionsCard(actions: List<MeAction>) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = BorderStroke(1.dp, Color(0xFFEDE7E1))
    ) {
        actions.forEachIndexed { i, a ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = a.onClick)
                    .heightIn(min = 52.dp)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(a.icon, null, tint = a.tint, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(14.dp))
                Text(
                    a.title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (a.tint == PrimaryBlue) SlateText else a.tint,
                    fontWeight = if (a.tint == PrimaryBlue) FontWeight.Normal else FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                if (a.tint == PrimaryBlue) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MutedText)
                }
            }
            if (i < actions.lastIndex) HorizontalDivider(color = BrandColors.Sand)
        }
    }
}

@Composable
private fun GreetingHeader(
    user: User?,
    orgName: String?,
    positionTitle: String,
    photoUrl: String?,
    onAvatarClick: () -> Unit
) {
    // La foto va a la izquierda, antes del nombre: es lo primero que se lee y deja claro de
    // quién es el inicio en un equipo que comparten varias personas.
    val greeting = remember {
        dayGreeting(Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).hour)
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Avatar(
            name = user?.displayName.orEmpty(),
            photoUrl = photoUrl,
            size = 54,
            modifier = Modifier.clip(CircleShape).clickable(onClick = onAvatarClick)
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = "$greeting, ${user?.displayName?.split(" ")?.firstOrNull() ?: "Usuario"}",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold,
                color = PrimaryBlue,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            // Con ficha, el puesto dice más que el rol: en un equipo de sucursal todas
            // las personas comparten el rol de la cuenta ("Empleado").
            val label = positionTitle.ifBlank { roleLabel(user?.role ?: UserRole.EMPLOYEE) }
            Text(
                text = if (!orgName.isNullOrBlank()) "$label · $orgName" else label,
                style = MaterialTheme.typography.bodyMedium,
                color = MutedText
            )
        }
    }
}

/** Esqueleto de [GreetingHeader]: foto, saludo y puesto, con el mismo alto. */
@Composable
private fun GreetingSkeleton() {
    val brush = rememberShimmerBrush()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        SkeletonBox(brush, Modifier.size(54.dp), CircleShape)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SkeletonBox(brush, Modifier.fillMaxWidth(0.7f).height(24.dp))
            SkeletonBox(brush, Modifier.fillMaxWidth(0.45f).height(14.dp), RoundedCornerShape(7.dp))
        }
    }
}

/** Esqueleto de lo que va debajo de las gráficas: un título y dos tarjetas como las de pendientes. */
@Composable
private fun BelowSectionSkeleton() {
    val brush = rememberShimmerBrush()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SkeletonBox(brush, Modifier.width(150.dp).height(18.dp), RoundedCornerShape(9.dp))
        repeat(2) { i ->
            Surface(shape = RoundedCornerShape(14.dp), color = Color.White, shadowElevation = 1.dp) {
                Row(
                    Modifier.fillMaxWidth().padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SkeletonBox(brush, Modifier.size(40.dp), RoundedCornerShape(12.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SkeletonBox(brush, Modifier.fillMaxWidth(if (i == 0) 0.65f else 0.5f).height(14.dp), RoundedCornerShape(7.dp))
                        SkeletonBox(brush, Modifier.fillMaxWidth(if (i == 0) 0.85f else 0.7f).height(11.dp), RoundedCornerShape(6.dp))
                    }
                }
            }
        }
    }
}

/** Esqueleto de [ShortcutsSection]: título y una fila de íconos, como los accesos reales. */
@Composable
private fun ShortcutsSkeleton() {
    val brush = rememberShimmerBrush()
    Column {
        Row(
            Modifier.fillMaxWidth().height(32.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SkeletonBox(brush, Modifier.width(96.dp).height(14.dp), RoundedCornerShape(7.dp))
            Spacer(Modifier.weight(1f))
            SkeletonBox(brush, Modifier.padding(end = 8.dp).width(44.dp).height(14.dp), RoundedCornerShape(7.dp))
        }
        BoxWithConstraints {
            val cols = when {
                maxWidth >= 720.dp -> 8
                maxWidth >= 560.dp -> 6
                else               -> 4
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(cols) {
                    Column(
                        Modifier.weight(1f).padding(vertical = 6.dp, horizontal = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        SkeletonBox(brush, Modifier.size(46.dp), RoundedCornerShape(14.dp))
                        Spacer(Modifier.height(8.dp))
                        SkeletonBox(brush, Modifier.fillMaxWidth(0.75f).height(10.dp), RoundedCornerShape(5.dp))
                        Spacer(Modifier.height(6.dp))
                        SkeletonBox(brush, Modifier.fillMaxWidth(0.5f).height(10.dp), RoundedCornerShape(5.dp))
                    }
                }
            }
        }
    }
}

private fun roleLabel(role: UserRole): String = when (role) {
    UserRole.OWNER    -> "Propietario"
    UserRole.ADMIN    -> "Administrador"
    UserRole.MANAGER  -> "Encargado"
    UserRole.EMPLOYEE -> "Empleado"
    UserRole.RESELLER -> "Revendedor"
}

/** Foto de la persona (la de su ficha de colaborador primero) o su inicial. */
@Composable
private fun Avatar(name: String, photoUrl: String?, size: Int, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(PrimaryBlue)
            .border(2.dp, BrandColors.Accent, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        if (!photoUrl.isNullOrBlank()) {
            ProductImage(
                imageUrl = photoUrl,
                contentDescription = "Foto de perfil",
                modifier = Modifier.size(size.dp)
            )
        } else {
            Text(
                text = (name.firstOrNull() ?: 'U').toString().uppercase(),
                color = Color.White,
                fontWeight = FontWeight.Bold,
                style = if (size >= 72) MaterialTheme.typography.headlineMedium
                        else MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center
            )
        }
    }
}

/**
 * Equipo de sucursal: quién lo está usando y el botón para dejarlo a otra persona. Va
 * en el Home porque es adonde se vuelve al terminar algo; el bloqueo por inactividad
 * cubre a quien se va sin tocarlo.
 */
@Composable
private fun OperatorBar(name: String, device: String, onSwitch: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = com.bakery.erp.ui.theme.BrandColors.PrimaryContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "Usando el equipo: $name",
                    fontWeight = FontWeight.SemiBold,
                    color = PrimaryBlue,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (device.isNotBlank()) {
                    Text(device, style = MaterialTheme.typography.bodySmall, color = MutedText, maxLines = 1)
                }
            }
            TextButton(onClick = onSwitch) { Text("Cambiar de persona", fontWeight = FontWeight.SemiBold) }
        }
    }
}

@Composable
private fun InviteCodeDialog(code: String?, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Compartir código de la panadería") },
        text = {
            Column {
                Text(
                    "Este código sirve para invitar a otros colaboradores a unirse a esta " +
                        "panadería. Después de que se registren con él, el administrador " +
                        "deberá otorgarles los permisos correspondientes — no quedan con " +
                        "acceso automático.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MutedText
                )
                Spacer(Modifier.height(14.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(PrimaryBlue.copy(alpha = 0.08f), RoundedCornerShape(10.dp))
                        .padding(vertical = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = code?.ifEmpty { "—" } ?: "—",
                        style = MaterialTheme.typography.headlineMedium,
                        color = PrimaryBlue,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !code.isNullOrEmpty(),
                onClick = {
                    shareText(
                        text = "Únete a mi panadería en BakeOS con este código: $code",
                        subject = "Código de invitación"
                    )
                }
            ) {
                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Compartir")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cerrar") }
        }
    )
}

/**
 * Buscador del lanzador. Va arriba, antes de alertas y gráficas: es lo primero que se ve y,
 * al escribir, todo lo demás se esconde y los resultados quedan pegados a la barra.
 */
@Composable
private fun ModuleSearchBar(query: String, onQueryChange: (String) -> Unit, onDone: () -> Unit) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier.fillMaxWidth(),
        placeholder = { Text("Buscar módulo: vender, fiado, horno…", color = MutedText) },
        leadingIcon = { Icon(Icons.Default.Search, null, tint = PrimaryBlue) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange(""); onDone() }) {
                    Icon(Icons.Default.Close, "Borrar búsqueda", tint = MutedText)
                }
            }
        },
        singleLine = true,
        shape = RoundedCornerShape(14.dp),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onDone() }),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = Color.White,
            unfocusedContainerColor = Color.White,
            focusedBorderColor = PrimaryBlue,
            unfocusedBorderColor = Color(0xFFE0D6CC)
        )
    )
}

/** Un acceso directo ya resuelto: el módulo con los colores de su sección. */
private data class ShortcutItem(val module: ModuleItem, val iconTint: Color, val iconBg: Color)

private fun shortcutFor(title: String): ShortcutItem? {
    val section = ALL_SECTIONS.firstOrNull { sec -> sec.modules.any { it.title == title } } ?: return null
    val module = section.modules.first { it.title == title }
    return ShortcutItem(module, section.iconColor, section.container)
}

/**
 * Accesos directos de la PERSONA (no de la cuenta): en el equipo de una sucursal cada
 * colaborador ve los suyos al identificarse con su PIN. Solo se pueden escoger módulos que
 * ya le aparecen en Módulos.
 *
 * Van en chico, como los íconos de la pantalla del teléfono (ícono arriba, nombre abajo, 4 por
 * fila): son lo primero del Inicio y con las fichas grandes empujaban las gráficas fuera de la
 * primera pantalla.
 */
@Composable
private fun ShortcutsSection(
    items: List<ShortcutItem>,
    onEdit: () -> Unit,
    onOpen: (String) -> Unit
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Mis accesos",
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleSmall,
                color = SlateText,
                modifier = Modifier.weight(1f)
            )
            // Texto tocable en vez de TextButton: el botón exige 48 dp de alto y separaba de más
            // el título de los íconos.
            Text(
                if (items.isEmpty()) "Agregar" else "Editar",
                color = PrimaryBlue,
                fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onEdit)
                    .padding(horizontal = 8.dp, vertical = 8.dp)
            )
        }
        if (items.isEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onEdit),
                shape = RoundedCornerShape(12.dp),
                color = PrimaryBlue.copy(alpha = 0.04f),
                border = BorderStroke(1.dp, PrimaryBlue.copy(alpha = 0.18f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Default.AddCircleOutline, null, tint = PrimaryBlue, modifier = Modifier.size(20.dp))
                    Text(
                        "Escoge los módulos que más usas para tenerlos aquí a un toque.",
                        style = MaterialTheme.typography.bodySmall,
                        color = SlateText
                    )
                }
            }
        } else {
            BoxWithConstraints {
                val cols = when {
                    maxWidth >= 720.dp -> 8
                    maxWidth >= 560.dp -> 6
                    else               -> 4
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items.chunked(cols).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            row.forEach { item ->
                                ShortcutTile(item, Modifier.weight(1f)) { onOpen(item.module.title) }
                            }
                            repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShortcutTile(item: ShortcutItem, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .background(item.iconBg, RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(item.module.icon, null, tint = item.iconTint, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.height(5.dp))
        Text(
            item.module.title,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = SlateText,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            minLines = 2
        )
    }
}

/**
 * Escoger accesos directos entre los módulos que la persona ve. El orden en el Home es el
 * orden en que los fue marcando: lo que ya tenía se queda en su lugar y lo nuevo va al final.
 */
@Composable
private fun ShortcutEditorDialog(
    sections: List<ModuleSection>,
    selected: List<String>,
    onSave: (List<String>) -> Unit,
    onDismiss: () -> Unit
) {
    var chosen by remember { mutableStateOf(selected) }
    fun toggle(title: String) {
        chosen = if (title in chosen) chosen - title else chosen + title
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Accesos directos") },
        text = {
            Column {
                Text(
                    "Solo aparecen los módulos a los que tienes acceso.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MutedText
                )
                Spacer(Modifier.height(8.dp))
                LazyColumn(modifier = Modifier.heightIn(max = 440.dp)) {
                    sections.forEach { section ->
                        item(key = "h_${section.title}") {
                            Text(
                                section.title,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.labelLarge,
                                color = SlateText,
                                modifier = Modifier.padding(top = 10.dp, bottom = 2.dp)
                            )
                        }
                        section.modules.forEach { module ->
                            item(key = "m_${module.title}") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { toggle(module.title) },
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = module.title in chosen,
                                        onCheckedChange = { toggle(module.title) }
                                    )
                                    Icon(module.icon, null, tint = section.iconColor, modifier = Modifier.size(20.dp))
                                    Spacer(Modifier.width(10.dp))
                                    Text(module.title, color = SlateText, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(chosen) }) { Text("Guardar", fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )
}

/**
 * Perfil de quien está en el Home. Con ficha de colaborador: nombre completo, puesto y
 * sucursal, y puede corregir su nombre y contacto (lo demás de la ficha es del encargado).
 * Sin ficha (cuenta propia no ligada): solo lo que se sabe de la cuenta.
 */
@Composable
private fun ProfileDialog(
    user: User,
    orgName: String?,
    employee: Employee?,
    photoUrl: String?,
    isSaving: Boolean,
    error: String?,
    savedVersion: Int,
    onSave: (name: String, phone: String, phoneAux: String, email: String) -> Unit,
    onDismiss: () -> Unit
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable(employee?.id) { mutableStateOf(employee?.name.orEmpty()) }
    var phone by rememberSaveable(employee?.id) { mutableStateOf(employee?.phone.orEmpty()) }
    var phoneAux by rememberSaveable(employee?.id) { mutableStateOf(employee?.phoneAux.orEmpty()) }
    var email by rememberSaveable(employee?.id) { mutableStateOf(employee?.email.orEmpty()) }
    // Guardado bien: vuelve a la vista de lectura, ya con los datos nuevos.
    val openedAtVersion = remember { savedVersion }
    LaunchedEffect(savedVersion) {
        if (savedVersion != openedAtVersion) editing = false
    }

    AlertDialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Avatar(name = employee?.name ?: user.displayName, photoUrl = photoUrl, size = 84)
                Spacer(Modifier.height(12.dp))
                if (!editing) {
                    Text(
                        employee?.name?.ifBlank { null } ?: user.displayName,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = SlateText,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(12.dp))
                    if (employee != null) {
                        ProfileLine(Icons.Default.WorkOutline, "Puesto", employee.positionTitle.ifBlank { "Sin puesto asignado" })
                        ProfileLine(Icons.Default.Store, "Sucursal", employee.branchName.ifBlank { "Sin sucursal asignada" })
                        ProfileLine(Icons.Default.Phone, "Teléfono", employee.phone.ifBlank { "—" })
                        ProfileLine(Icons.Default.PhoneAndroid, "Teléfono adicional", employee.phoneAux.ifBlank { "—" })
                        ProfileLine(Icons.Default.Email, "Correo", employee.email.ifBlank { "—" })
                    } else {
                        ProfileLine(Icons.Default.Badge, "Rol", roleLabel(user.role))
                        if (!orgName.isNullOrBlank()) ProfileLine(Icons.Default.Store, "Panadería", orgName)
                        if (user.email.isNotBlank()) ProfileLine(Icons.Default.Email, "Correo", user.email)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Tu usuario no está ligado a una ficha de colaborador, por eso no hay " +
                                "puesto ni sucursal que mostrar.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MutedText,
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    OutlinedTextField(
                        value = name, onValueChange = { name = it },
                        label = { Text("Nombre completo") },
                        singleLine = true, enabled = !isSaving,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = phone, onValueChange = { phone = it },
                        label = { Text("Teléfono") },
                        singleLine = true, enabled = !isSaving,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = phoneAux, onValueChange = { phoneAux = it },
                        label = { Text("Teléfono adicional") },
                        singleLine = true, enabled = !isSaving,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = email, onValueChange = { email = it },
                        label = { Text("Correo") },
                        singleLine = true, enabled = !isSaving,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "El puesto, la sucursal y lo demás de tu ficha lo cambia tu encargado.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MutedText
                    )
                }
                if (error != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            when {
                employee == null -> TextButton(onClick = onDismiss) { Text("Cerrar") }
                !editing -> TextButton(onClick = {
                    name = employee.name
                    phone = employee.phone
                    phoneAux = employee.phoneAux
                    email = employee.email
                    editing = true
                }) {
                    Icon(Icons.Default.Edit, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Editar mis datos")
                }
                else -> TextButton(
                    enabled = !isSaving && name.isNotBlank(),
                    onClick = { onSave(name, phone, phoneAux, email) }
                ) {
                    if (isSaving) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text("Guardar", fontWeight = FontWeight.SemiBold)
                }
            }
        },
        dismissButton = {
            if (employee != null) {
                TextButton(
                    enabled = !isSaving,
                    onClick = { if (editing) editing = false else onDismiss() }
                ) { Text(if (editing) "Cancelar" else "Cerrar") }
            }
        }
    )
}

@Composable
private fun ProfileLine(icon: ImageVector, label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = PrimaryBlue, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MutedText)
            Text(value, style = MaterialTheme.typography.bodyMedium, color = SlateText)
        }
    }
}

private fun navigateAlert(alert: HomeAlert, navigate: (HomeModule) -> Unit) {
    val module = when (alert.target) {
        AlertTarget.LOW_STOCK_INGREDIENTS  -> HomeModule.INSUMOS
        AlertTarget.UPCOMING_MAINTENANCE   -> HomeModule.ACTIVOS_FIJOS
        AlertTarget.IN_TRANSIT_DISPATCH    -> HomeModule.REPARTO
        AlertTarget.STALE_PRODUCTION_LOT   -> HomeModule.PRODUCCION
        AlertTarget.LATE_PRODUCTION_ORDER  -> HomeModule.PEDIDOS
        AlertTarget.OVERDUE_CASH_SESSION   -> HomeModule.PUNTO_DE_VENTA
        AlertTarget.DISPATCH_PRICE_MISSING -> HomeModule.LISTAS_PRECIOS
        AlertTarget.OVERDUE_PURCHASE       -> HomeModule.COMPRAS
        AlertTarget.EXPIRING_INGREDIENT    -> HomeModule.INSUMOS
        AlertTarget.CREDIT_OVERDUE         -> HomeModule.CREDITOS
        AlertTarget.STOCK_REPLENISHMENT    -> HomeModule.PRODUCCION
    }
    navigate(module)
}

@Composable
private fun SectionHeader(section: ModuleSection) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .background(section.container, RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(section.icon, null, tint = section.iconColor, modifier = Modifier.size(17.dp))
        }


        Text(
            text = section.title,
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.titleSmall,
            color = SlateText
        )
        HorizontalDivider(modifier = Modifier.weight(1f), color = Color(0xFFE0D6CC), thickness = 1.dp)
    }
}

/** Rejilla de fichas que se adapta al ancho; la usan el lanzador y los accesos directos. */
@Composable
private fun <T> ResponsiveGrid(
    items: List<T>,
    onClick: (T) -> Unit,
    cell: @Composable (item: T, modifier: Modifier, onClick: () -> Unit) -> Unit
) {
    BoxWithConstraints {
        val cols = when {
            maxWidth >= 720.dp -> 5
            maxWidth >= 560.dp -> 4
            maxWidth >= 400.dp -> 3
            else               -> 2
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items.chunked(cols).forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    row.forEach { item -> cell(item, Modifier.weight(1f)) { onClick(item) } }
                    repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun ModuleCard(
    module: ModuleItem,
    iconTint: Color,
    iconBg: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Card(
        modifier = modifier.clickable { onClick() },
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = BorderStroke(1.dp, Color(0xFFEDE7E1))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .background(iconBg, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(module.icon, null, tint = iconTint, modifier = Modifier.size(20.dp))
            }
            Text(
                module.title,
                fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.labelLarge,
                color = SlateText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                module.subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
