package com.bakery.erp.model

/**
 * Cómo se reparte el gas del cilindro estacionario de una sucursal, y cuánto de su luz es de la
 * pachería (12 nov 2026). Firestore: `costSplits/{branchId}`. Lo edita el dueño en "Reparto de
 * gastos" (desde Costo estándar) y puede cambiarlo cuando quiera: son estimaciones.
 *
 * Un solo cilindro da gas al horno, a la cocina del restaurante y a las ollas de los paches, y
 * llega una sola factura. Sin reparto, todo el gas de Bombero encarecía el pan; y en Democracia,
 * cuyo cilindro es 100% del restaurante, el gas se le cargaba a la tienda.
 *
 * Los porcentajes suman 100. Sin documento (o todo en 0) el gas sigue el centro de costo con que
 * se anotó, como siempre.
 */
data class BranchCostSplit(
    val branchId: String = "",
    val branchName: String = "",
    /** Horno y panaderos: el pan de la planta. */
    val gasPlantPercent: Double = 0.0,
    val gasPacheriaPercent: Double = 0.0,
    /** La cocina del restaurante: no es costo de ninguna tienda ni del pan (va aparte en Generales). */
    val gasRestaurantPercent: Double = 0.0,
    val gasStorePercent: Double = 0.0,
    /** Q al mes de luz que gasta la pachería. Se le quita a la planta y se le carga a los paches. */
    val pacheriaPowerMonthly: Double = 0.0,
    /**
     * Paches hechos sin lote en [manualPachesPeriod] ("YYYY-MM"), contados como normales: los de
     * antes de usar el sistema (noviembre 2026 empezó a medias). Solo cuentan para ese mes.
     */
    val manualPaches: Double = 0.0,
    val manualPachesPeriod: String = "",
    val updatedAt: Long = 0L,
    val updatedByName: String = ""
) {
    val gasTotalPercent: Double
        get() = gasPlantPercent + gasPacheriaPercent + gasRestaurantPercent + gasStorePercent
    val hasGasSplit: Boolean get() = gasTotalPercent > 0.0

    /** Los paches sin lote, si son de [period]. */
    fun manualPachesFor(period: String): Double = if (manualPachesPeriod == period) manualPaches else 0.0
}

/** Las partes (0..1) en que se reparte un gasto de gas. Suman 1. */
data class GasShares(val plant: Double, val pacheria: Double, val restaurant: Double, val store: Double)

/** Partes del gas según el reparto; null si la sucursal no tiene reparto (se usa el centro de costo). */
fun BranchCostSplit?.gasShares(): GasShares? {
    if (this == null || !hasGasSplit) return null
    val t = gasTotalPercent
    return GasShares(gasPlantPercent / t, gasPacheriaPercent / t, gasRestaurantPercent / t, gasStorePercent / t)
}

/**
 * Gas de cocina (propano del cilindro), no gasolina. Lo marca la categoría
 * [ExpenseCategory.GAS] (13 nov 2026). Lo anotado antes cayó en "Transporte / Combustible" y se
 * sigue reconociendo por el nombre ("Gas", "Gas cilindro", "Gas propano"). Generales y Reparto no
 * se reparten: alguien los mandó ahí a propósito.
 */
val Expense.isCookingGas: Boolean
    get() {
        // Generales/Reparto no se reparten; marcado Restaurante ya es todo de la cocina.
        if (CostCenter.isShared(costCenter) || costCenter == CostCenter.RESTAURANT) return false
        // La categoría manda; el nombre queda para lo anotado antes de que existiera.
        if (category == ExpenseCategory.GAS) return true
        return looksLikeCookingGas(name)
    }

/** "Gas", "Gas propano", "Cilindro"… y no "Gasolina" ni "Diesel". */
fun looksLikeCookingGas(name: String): Boolean {
    val n = name.trim().lowercase()
    if (n.contains("gasolina") || n.contains("diesel") || n.contains("diésel")) return false
    return n == "gas" || n.startsWith("gas ") || n.contains("propano") || n.contains("cilindro")
}
