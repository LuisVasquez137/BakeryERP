package com.bakery.erp.model

enum class BranchCapability {
    CAN_PRODUCE,
    CAN_SELL,
    IS_WAREHOUSE,
    /**
     * Tiene cocina de restaurante en el mismo local (Bombero, Democracia, Almolonga; nov 2026).
     * Sus gastos se pueden cargar a [CostCenter.RESTAURANT] y en la rentabilidad sale como
     * renglón propio: sus ventas de caja (canal restaurante) contra lo suyo.
     */
    HAS_RESTAURANT
}
