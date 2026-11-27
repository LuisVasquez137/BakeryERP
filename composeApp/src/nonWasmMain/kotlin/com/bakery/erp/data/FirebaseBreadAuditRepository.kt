package com.bakery.erp.data

import com.bakery.erp.domain.BreadAuditRepository
import com.bakery.erp.model.BreadAuditReview
import com.bakery.erp.model.breadAuditId
import dev.gitlive.firebase.firestore.DocumentSnapshot
import dev.gitlive.firebase.firestore.FirebaseFirestore
import dev.gitlive.firebase.firestore.Timestamp
import dev.gitlive.firebase.firestore.toMilliseconds
import dev.gitlive.firebase.firestore.where
import kotlin.time.Clock

class FirebaseBreadAuditRepository(
    private val firestore: FirebaseFirestore
) : BreadAuditRepository {

    private fun auditsCol(companyId: String) = firestore.collection("companies/$companyId/breadAudits")
    private fun entriesCol(companyId: String, auditId: String) =
        firestore.collection("companies/$companyId/breadAudits/$auditId/entries")

    override suspend fun getReviewsForDate(companyId: String, date: String): List<BreadAuditReview> =
        auditsCol(companyId).where { "date" equalTo date }.get().documents.map { it.toReview() }

    override suspend fun getReviewHistory(companyId: String, date: String, branchId: String): List<BreadAuditReview> =
        entriesCol(companyId, breadAuditId(date, branchId)).get().documents
            .map { it.toReview() }
            .sortedByDescending { it.reviewedAt }

    override suspend fun markReviewed(companyId: String, review: BreadAuditReview): BreadAuditReview {
        val auditId = breadAuditId(review.date, review.branchId)
        val now = Clock.System.now().toEpochMilliseconds()
        val entryRef = entriesCol(companyId, auditId).document
        val saved = review.copy(id = auditId, reviewedAt = now)
        // Primero la entrada del historial: si se corta antes del encabezado, la lista del día
        // no la muestra como revisada y se vuelve a revisar (otra entrada, nada se pierde).
        entryRef.set(saved.toMap(entryRef.id))
        auditsCol(companyId).document(auditId).set(saved.toMap(auditId))
        return saved
    }

    private fun BreadAuditReview.toMap(docId: String): Map<String, Any?> = firestoreSafeOf(
        "id" to docId,
        "date" to date,
        "branchId" to branchId,
        "branchName" to branchName,
        "reviewedAt" to reviewedAt,
        "reviewedByUserId" to reviewedByUserId,
        "reviewedByName" to reviewedByName,
        "note" to note,
        "lostAtReview" to lostAtReview,
        "progressAtReview" to progressAtReview,
        "signature" to signature,
        "reviewCount" to reviewCount
    )

    private fun DocumentSnapshot.toReview(): BreadAuditReview = BreadAuditReview(
        id = id,
        date = get<String?>("date") ?: "",
        branchId = get<String?>("branchId") ?: "",
        branchName = get<String?>("branchName") ?: "",
        reviewedAt = readMillis("reviewedAt"),
        reviewedByUserId = get<String?>("reviewedByUserId") ?: "",
        reviewedByName = get<String?>("reviewedByName") ?: "",
        note = get<String?>("note") ?: "",
        lostAtReview = readDouble("lostAtReview"),
        progressAtReview = get<String?>("progressAtReview") ?: "",
        signature = get<String?>("signature") ?: "",
        reviewCount = readDouble("reviewCount").toInt()
    )

    private fun DocumentSnapshot.readMillis(field: String): Long =
        runCatching { get<Timestamp?>(field)?.toMilliseconds()?.toLong() }.getOrNull()
            ?: runCatching { get<Long?>(field) }.getOrNull()
            ?: runCatching { get<Double?>(field)?.toLong() }.getOrNull() ?: 0L

    private fun DocumentSnapshot.readDouble(field: String): Double =
        runCatching { get<Double?>(field) }.getOrNull()
            ?: runCatching { get<Long?>(field)?.toDouble() }.getOrNull() ?: 0.0
}
