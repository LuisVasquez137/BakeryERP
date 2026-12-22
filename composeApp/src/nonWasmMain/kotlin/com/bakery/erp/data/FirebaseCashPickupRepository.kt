package com.bakery.erp.data

import com.bakery.erp.domain.CashPickupRepository
import com.bakery.erp.domain.CashPickupRequest
import com.bakery.erp.model.CashPickupCode
import dev.gitlive.firebase.Firebase
import dev.gitlive.firebase.firestore.FirebaseFirestore
import dev.gitlive.firebase.functions.functions
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable

class FirebaseCashPickupRepository(
    private val firestore: FirebaseFirestore
) : CashPickupRepository {

    // Misma región que functions/access/cashPickup.js.
    private val functions by lazy { Firebase.functions("us-central1") }

    override suspend fun requestCode(companyId: String, adminUserId: String, sessionId: String): CashPickupRequest {
        val r = functions.httpsCallable("retiroPedirCodigo")
            .invoke(RequestCode(companyId, adminUserId, sessionId))
            .data<RequestCodeResponse>()
        return CashPickupRequest(requestId = r.solicitudId, devices = r.aparatos)
    }

    override suspend fun verifyCode(companyId: String, adminUserId: String, requestId: String, code: String) {
        functions.httpsCallable("retiroVerificarCodigo")
            .invoke(VerifyCode(companyId, adminUserId, requestId, code))
    }

    override fun observeMyCode(userId: String): Flow<CashPickupCode?> =
        firestore.document("cashPickupCodes/$userId").snapshots.map { doc ->
            if (!doc.exists || runCatching { doc.get<Boolean?>("vigente") }.getOrNull() != true) return@map null
            CashPickupCode(
                requestId = runCatching { doc.get<String?>("solicitudId") }.getOrNull() ?: "",
                code = runCatching { doc.get<String?>("code") }.getOrNull() ?: "",
                place = runCatching { doc.get<String?>("place") }.getOrNull() ?: "",
                expiresAt = runCatching { doc.get<Long?>("expiresAt") }.getOrNull() ?: 0L
            )
        }

    @Serializable
    private data class RequestCode(val companyId: String, val adminUserId: String, val sessionId: String)

    @Serializable
    private data class RequestCodeResponse(val solicitudId: String = "", val aparatos: Int = 0)

    @Serializable
    private data class VerifyCode(
        val companyId: String,
        val adminUserId: String,
        val solicitudId: String,
        val codigo: String
    )
}
