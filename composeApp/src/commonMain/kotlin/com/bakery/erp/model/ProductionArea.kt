package com.bakery.erp.model

/**
 * Quién hace un producto dentro de la planta. La panadería es lo de siempre (vacío, así todos
 * los documentos viejos ya son de panadería sin migrar). La pachería de Bombero hace los paches:
 * tiene su propia gente y su propia pantalla, y sus pedidos y lotes nunca se mezclan con los del
 * pan (ver `arquitectura/produccion.md`, "Pachería").
 *
 * Vive en el producto, y el pedido y el lote la copian: un pedido o un lote es de UNA sola área.
 */
object ProductionArea {
    const val BAKERY = ""
    const val PACHERIA = "PACHERIA"

    val all = listOf(BAKERY, PACHERIA)

    /** Lo desconocido se lee como panadería: es lo que ya veían los panaderos. */
    fun normalize(area: String?): String = if (area == PACHERIA) PACHERIA else BAKERY

    fun label(area: String): String = when (normalize(area)) {
        PACHERIA -> "Pachería"
        else -> "Panadería"
    }
}

/** El área de este producto, ya normalizada. */
val Product.area: String get() = ProductionArea.normalize(productionArea)
