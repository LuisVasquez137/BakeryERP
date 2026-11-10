package com.bakery.erp.model

/**
 * Línea del conteo de pan: un producto contado. La diferencia y el impacto
 * económico se persisten denormalizados para reporte sin recalcular.
 */
data class BreadCountLine(
    val id: String = "",
    val productId: String = "",
    val productName: String = "",
    /** Stock esperado al momento de iniciar el conteo (snapshot de FinishedProductStock). */
    val expectedStock: Double = 0.0,
    /** Conteo físico real. */
    val countedStock: Double = 0.0,
    /** countedStock − expectedStock. Negativo = faltante, positivo = sobrante. */
    val difference: Double = 0.0,
    /** Solo requerido si difference != 0 (faltante: razón; sobrante: AJUSTE). */
    val reason: String = "",
    val reasonNote: String = "",
    /** Snapshot de avgUnitCost al iniciar conteo. Permite valorar la merma. */
    val unitCostSnapshot: Double = 0.0,
    /** difference × unitCostSnapshot. Negativo si faltante. */
    val valueImpact: Double = 0.0,
    /**
     * Del faltante, cuánto se vendió como grupo de precio ("Pan Q0.50"). Se fija al cerrar.
     */
    val soldAsGroup: Double = 0.0,
    /**
     * Del faltante, cuánto fue pan de colaborador anotado en caja (sin tipo, por grupo). Se fija
     * al cerrar. Ver `allocateGroupSales`.
     */
    val staffBread: Double = 0.0,
    /**
     * Del faltante, cuánto fue pan de grupo de los platillos del restaurante ("Pan pequeño" →
     * 1 de Q0.50). Se fija al cerrar. Ver `allocateGroupSales`.
     */
    val restaurantBread: Double = 0.0,
    /**
     * Merma real de la línea: faltante − [soldAsGroup] − [staffBread] − [restaurantBread]. `null` en conteos anteriores al
     * reparto por grupo, donde todo faltante era merma ([effectiveWaste] cae a eso).
     */
    val wasteQuantity: Double? = null,
    /**
     * En el conteo a ciegas, si ya se escribió un número (0 incluido). Vacío ≠ 0: no se puede
     * terminar de contar con renglones vacíos. `true` en los conteos viejos (venían prellenados).
     */
    val counted: Boolean = true,
    /** Por qué entró al conteo de la noche (`CountPickReason`). Vacío en conteos viejos. */
    val pickReason: String = ""
)

/** Unidades de merma de la línea, para reportes. */
val BreadCountLine.effectiveWaste: Double
    get() = wasteQuantity ?: if (difference < 0) -difference else 0.0

/**
 * Razones para una línea con faltante. Se persisten como el string del enum (`name`)
 * para deserialización resiliente.
 */
object BreadCountReason {
    const val VENCIDO     = "VENCIDO"
    const val DANADO      = "DANADO"
    const val REGALO      = "REGALO"
    const val ROBO        = "ROBO"
    const val DESCONOCIDO = "DESCONOCIDO"
    const val OTRO        = "OTRO"
    /** Diferencia positiva → ajuste por sobrante. */
    const val SOBRANTE    = "SOBRANTE"
    /**
     * Pan de un grupo de precio que faltó en el conteo y no se cobró en caja. No se le pide
     * razón a la encargada por pan (no sabe qué tipo se vendió): se pone sola al cerrar y el
     * cuadre del grupo muestra cuánto fue. No va en [SHORTAGE_REASONS].
     */
    const val FALTANTE_GRUPO = "FALTANTE_GRUPO"

    val SHORTAGE_REASONS = listOf(VENCIDO, DANADO, REGALO, ROBO, DESCONOCIDO, OTRO)

    /**
     * "Desconocido" y "Otro" piden nota (nov 2026): sin ella son la salida fácil para no
     * explicar nada, y es justo lo que el dueño necesita leer.
     */
    fun needsNote(reason: String) = reason == DESCONOCIDO || reason == OTRO

    fun label(reason: String) = when (reason) {
        VENCIDO     -> "Vencido"
        DANADO      -> "Dañado"
        REGALO      -> "Regalo / cortesía"
        ROBO        -> "Robo / sustracción"
        DESCONOCIDO -> "Desconocido"
        OTRO        -> "Otro"
        SOBRANTE    -> "Sobrante"
        FALTANTE_GRUPO -> "Pan de grupo sin cobrar"
        else        -> reason
    }
}
