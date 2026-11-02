package com.bakery.erp.domain

import com.bakery.erp.model.BankAccount
import com.bakery.erp.model.PosTerminal
import kotlinx.coroutines.flow.Flow

/** Catálogo de cuentas bancarias y terminales POS. Lo lee todo el personal; sin saldos. */
interface BankAccountRepository {
    fun observeBankAccounts(companyId: String): Flow<List<BankAccount>>
    suspend fun getBankAccounts(companyId: String): List<BankAccount>
    /** Con id vacío crea uno nuevo; devuelve el guardado (el id es el mismo de su `MoneyAccount`). */
    suspend fun saveBankAccount(companyId: String, account: BankAccount): BankAccount

    fun observeTerminals(companyId: String): Flow<List<PosTerminal>>
    suspend fun getTerminals(companyId: String): List<PosTerminal>
    suspend fun saveTerminal(companyId: String, terminal: PosTerminal): PosTerminal
}
