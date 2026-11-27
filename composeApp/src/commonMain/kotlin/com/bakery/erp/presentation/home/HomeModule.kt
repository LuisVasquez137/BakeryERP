package com.bakery.erp.presentation.home

/**
 * Los módulos del lanzador del Home. Antes cada uno era solo su texto ("Punto de venta") y
 * tres `when` aparte (navegar, permiso, alertas) tenían que escribirlo igual: si una tarjeta
 * se renombraba, su botón dejaba de abrir sin que nada avisara. Con el enum los `when` son
 * exhaustivos y el compilador marca el que falte.
 *
 * [title] es lo que se ve en la tarjeta Y la llave con la que se guardan los accesos directos
 * de cada persona (`shortcutRepository`). Cambiar un título rompe los accesos guardados con el
 * nombre viejo: si se renombra, agregar el viejo a [legacyTitles].
 */
enum class HomeModule(val title: String, val legacyTitles: Set<String> = emptySet()) {
    // Operaciones
    RECETAS("Recetas"),
    PEDIDOS("Pedidos"),
    PRODUCCION("Producción"),
    PACHERIA("Pachería"),
    PREPARACIONES("Preparaciones"),
    LOTES_PREPARACION("Lotes de preparación"),
    ANOTAR_MATERIAL("Anotar material"),
    ASISTENCIA("Asistencia"),
    ANOTAR_GASTO("Anotar gasto"),

    // Inventario
    INSUMOS("Insumos"),
    COMPRAS("Compras"),
    DESPACHO("Despacho"),
    REPARTO("Reparto"),
    INVENTARIO_TIENDA("Inventario tienda"),
    TRASLADOS("Traslados y solicitudes"),
    CONTEO_PAN("Conteo de pan"),
    AUDITORIA_PAN("Auditoría del pan"),

    // Ventas
    PRODUCTOS("Productos"),
    LISTAS_PRECIOS("Listas de precios"),
    PEDIDOS_CLIENTES("Pedidos de clientes"),
    REVENDEDORES("Revendedores"),
    PUNTO_DE_VENTA("Punto de venta"),
    HISTORIAL_VENTAS("Historial de ventas"),
    CUADRE_SORPRESA("Cuadre sorpresa"),
    SALIDAS_MOSTRADOR("Salidas del mostrador"),
    OFERTAS("Ofertas"),
    CREDITOS("Créditos"),
    CUENTAS_EQUIPO("Cuentas del equipo"),
    APUNTAR_COLABORADOR("Apuntar a colaborador"),
    MI_CUENTA("Mi cuenta"),

    // Administración
    REPORTES("Reportes"),
    CUMPLEANOS("Cumpleaños"),
    CONFIGURACION("Configuración"),
    FACTURACION("Facturación"),
    BITACORA_CAJAS("Bitácora de cajas"),
    PROVEEDORES("Proveedores"),
    TESORERIA("Tesorería"),
    CUENTAS_BANCARIAS("Cuentas bancarias"),
    PLANILLA("Planilla"),
    GASTOS("Gastos"),
    COSTOS_FIJOS("Costos fijos"),
    SUCURSALES("Sucursales"),
    USUARIOS("Usuarios"),
    COLABORADORES("Colaboradores"),
    PUESTOS("Puestos"),
    TURNOS("Turnos"),
    ACTIVOS_FIJOS("Activos fijos"),
    CAJAS("Cajas"),
    CATEGORIAS_POS("Categorías POS"),
    EMPAQUES("Empaques"),
    PAN_EN_PLATILLOS("Pan en platillos"),
    PAGO_CON_TARJETA("Pago con tarjeta");

    companion object {
        /** El módulo de un acceso directo guardado (por su título actual o uno viejo). */
        fun fromTitle(title: String): HomeModule? =
            entries.firstOrNull { it.title == title || title in it.legacyTitles }
    }
}
