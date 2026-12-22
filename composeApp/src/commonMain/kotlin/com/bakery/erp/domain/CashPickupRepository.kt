package com.bakery.erp.domain

import com.bakery.erp.model.CashPickupCode
import kotlinx.coroutines.flow.Flow

/** Código al teléfono del administrador que se lleva efectivo de una caja. */
interface CashPickupRepository {
    /** Genera el código y se lo manda a [adminUserId]. La caja nunca lo recibe de vuelta. */
    suspend fun requestCode(companyId: String, adminUserId: String, sessionId: String): CashPickupRequest

    /** Lanza con el mensaje para mostrar si no es el código. Al acertar, el código se gasta. */
    suspend fun verifyCode(companyId: String, adminUserId: String, requestId: String, code: String)

    /** El código vigente de la cuenta con la que se entró; null = no hay. */
    fun observeMyCode(userId: String): Flow<CashPickupCode?>
}

/** [devices] = a cuántos aparatos les llegó la notificación. */
data class CashPickupRequest(val requestId: String, val devices: Int)
