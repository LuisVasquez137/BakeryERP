package com.bakery.erp.domain

import com.bakery.erp.model.Expense
import com.bakery.erp.model.MoneyAccount
import com.bakery.erp.model.TreasuryMovement
import com.bakery.erp.model.TreasurySettings
import kotlinx.coroutines.flow.Flow

/** Caja general y cuentas de banco. Ver `model/Treasury.kt`. */
interface TreasuryRepository {
    fun observeAccounts(companyId: String): Flow<List<MoneyAccount>>
    suspend fun saveAccount(companyId: String, account: MoneyAccount): MoneyAccount

    fun observeMovements(companyId: String): Flow<List<TreasuryMovement>>

    /**
     * Guarda uno o varios movimientos juntos (un traslado son dos renglones). Con id ya puesto se
     * escribe en ese documento: así los de id fijo (sueldo del mes, retiro de un turno) no se
     * duplican con un doble toque.
     */
    suspend fun addMovements(companyId: String, movements: List<TreasuryMovement>)

    /** Borra el movimiento y, si es un traslado, su otra mitad; si trae gasto (sueldo, cargo del banco), también el gasto. */
    suspend fun deleteMovement(companyId: String, movement: TreasuryMovement)

    suspend fun getSettings(companyId: String): TreasurySettings
    suspend fun saveSettings(companyId: String, settings: TreasurySettings)

    /**
     * Movimiento que además es gasto del mes (sueldo del dueño, cargo del banco). El gasto va con
     * `paidFrom = GENERAL` y sin cuenta: el movimiento ya saca el dinero, con cuenta se restaría dos veces.
     */
    suspend fun addMovementWithExpense(companyId: String, movement: TreasuryMovement, expense: Expense)
}
