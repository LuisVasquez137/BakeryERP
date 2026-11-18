package com.bakery.erp.domain

import com.bakery.erp.model.CreditAccount
import com.bakery.erp.model.CreditAccountType
import com.bakery.erp.model.CreditMovement
import com.bakery.erp.model.CreditMovementType
import com.bakery.erp.model.DispatchNote
import com.bakery.erp.model.User
import com.bakery.erp.model.customerDeliveryChargeId
import com.bakery.erp.model.isForCustomer

/**
 * Carga a la cuenta de crédito del cliente lo que se le entregó en [note] (13 nov 2026: paches de
 * Jardines y La Esperanza, a crédito). Id fijo por nota ([customerDeliveryChargeId]): reintentar
 * escribe el mismo cargo. La cuenta es la que tiene el cliente en `creditAccountId`; si no tiene,
 * la de su mismo nombre, y si tampoco, se crea; el cliente queda apuntando a ella.
 * Devuelve la cuenta cargada.
 */
suspend fun chargeCustomerDelivery(
    credit: CreditRepository,
    customers: ExternalCustomerRepository,
    companyId: String,
    note: DispatchNote,
    total: Double,
    deliveredOn: String,
    user: User
): CreditAccount {
    require(note.isForCustomer) { "La nota no es de un cliente" }
    val customer = customers.getCustomer(companyId, note.destinationCustomerId)
        ?: error("No se encontró al cliente ${note.destinationCustomerName}")
    val account = customer.creditAccountId.ifEmpty { null }?.let { credit.getAccount(companyId, it) }
        ?: credit.getAccounts(companyId).firstOrNull {
            it.type != CreditAccountType.EMPLOYEE && it.name.trim().equals(customer.name.trim(), ignoreCase = true)
        }
        ?: credit.saveAccount(companyId, CreditAccount(
            type = CreditAccountType.PERSON, name = customer.name, phone = customer.phone,
            notes = "Cliente: lo despachado se le carga aquí"
        ))
    if (customer.creditAccountId != account.id) {
        runCatching { customers.saveCustomer(companyId, customer.copy(creditAccountId = account.id)) }
    }
    credit.setMovement(companyId, CreditMovement(
        id = customerDeliveryChargeId(note.id),
        accountId = account.id,
        accountName = account.name,
        type = CreditMovementType.SALE,
        amount = total,
        description = "Despacho ${note.shiftName.ifBlank { "" }} entregado el $deliveredOn".replace("  ", " "),
        branchId = note.originBranchId,
        branchName = note.originBranchName,
        createdByUserId = user.id,
        createdByUserName = user.displayName,
        createdByEmployeeId = user.operatorEmployeeId
    ))
    return account
}
