package com.bakery.erp.model

/**
 * Cuenta de banco de la empresa: banco, número y para qué se usa. **Sin saldo.**
 *
 * Es un catálogo aparte de [MoneyAccount] (mismo id) porque lo lee todo el personal —la cajera
 * necesita el número para llenar la boleta del depósito— y el saldo solo lo ve quien maneja la
 * tesorería. `companies/{c}/bankAccounts/{id}`.
 */
data class BankAccount(
    val id: String = "",
    val bankName: String = "",
    val accountNumber: String = "",
    val holderName: String = "",
    val accountType: String = BankAccountType.MONETARY,
    /** Aparece al depositar el efectivo de una caja. */
    val receivesDeposits: Boolean = true,
    /** Los clientes transfieren a esta cuenta (Zigi, BAC…). */
    val receivesTransfers: Boolean = false,
    /** Se ofrece al pagar facturas de proveedor. */
    val paysSuppliers: Boolean = true,
    val active: Boolean = true,
    val sortOrder: Int = 0,
    val createdAt: Long = 0L
) {
    /** "BAC · 90123456": lo que se ve en todas las listas. */
    val label: String get() = listOf(bankName, accountNumber).filter { it.isNotBlank() }.joinToString(" · ")
}

object BankAccountType {
    const val MONETARY = "MONETARY"
    const val SAVINGS = "SAVINGS"

    fun label(type: String) = when (type) {
        SAVINGS -> "Ahorro"
        else -> "Monetaria"
    }
}

/**
 * Máquina POS para cobrar con tarjeta. Cuáles sucursales tienen y cuáles no es solo esta lista:
 * una sucursal sin terminal no cobra con tarjeta.
 *
 * Las tarifas van con fecha ([rateFromDates], [ratePercents], [monthlyRents] en paralelo: el SDK
 * no guarda listas de objetos). Cuando el banco cambia la comisión se agrega una tarifa nueva y lo
 * cobrado antes se queda con la de antes. `companies/{c}/posTerminals/{id}`.
 */
data class PosTerminal(
    val id: String = "",
    val name: String = "",
    val branchId: String = "",
    val branchName: String = "",
    /** Cajas donde se usa. Vacío = todas las cajas de la sucursal. */
    val registerIds: List<String> = emptyList(),
    /** Cuenta donde el banco deposita lo cobrado. */
    val bankAccountId: String = "",
    val rateFromDates: List<Long> = emptyList(),
    /** Comisión en % sobre lo cobrado (3.5 = 3.5 %). */
    val ratePercents: List<Double> = emptyList(),
    /** Renta fija al mes aparte de la comisión. 0 = no cobran renta. */
    val monthlyRents: List<Double> = emptyList(),
    val active: Boolean = true,
    val createdAt: Long = 0L
) {
    val rates: List<PosTerminalRate>
        get() = rateFromDates.indices.map { i ->
            PosTerminalRate(
                fromDate = rateFromDates[i],
                percent = ratePercents.getOrElse(i) { 0.0 },
                monthlyRent = monthlyRents.getOrElse(i) { 0.0 }
            )
        }.sortedBy { it.fromDate }

    /** La tarifa vigente en [date]: la última que empezó antes. Antes de la primera, la primera. */
    fun rateAt(date: Long): PosTerminalRate =
        rates.lastOrNull { it.fromDate <= date } ?: rates.firstOrNull() ?: PosTerminalRate()

    fun usedBy(branchId: String, registerId: String): Boolean =
        this.branchId == branchId && (registerIds.isEmpty() || registerId in registerIds)

    fun withRates(rates: List<PosTerminalRate>): PosTerminal {
        val sorted = rates.sortedBy { it.fromDate }
        return copy(
            rateFromDates = sorted.map { it.fromDate },
            ratePercents = sorted.map { it.percent },
            monthlyRents = sorted.map { it.monthlyRent }
        )
    }
}

data class PosTerminalRate(
    val fromDate: Long = 0L,
    val percent: Double = 0.0,
    val monthlyRent: Double = 0.0
)

/**
 * La terminal que cobró en esa caja. Si hay una solo para la caja y otra para toda la sucursal,
 * gana la de la caja.
 */
fun List<PosTerminal>.terminalFor(branchId: String, registerId: String): PosTerminal? {
    val candidates = filter { it.usedBy(branchId, registerId) }
    return candidates.firstOrNull { registerId in it.registerIds } ?: candidates.firstOrNull()
}

/** Comisión de un cobro con tarjeta, redondeada al centavo. */
fun posCommission(amount: Double, percent: Double): Double =
    kotlin.math.round(amount * percent) / 100.0
