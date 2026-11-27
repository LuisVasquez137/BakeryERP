package com.bakery.erp.domain

import com.bakery.erp.model.BreadAuditReview

/**
 * Revisiones de la auditoría del pan (`companies/{c}/breadAudits/{fecha}_{sucursal}`, con el
 * historial en `entries/`). Ver `model/BreadAudit.kt`.
 */
interface BreadAuditRepository {
    /** La última revisión de cada sucursal en ese día (yyyy-MM-dd): una consulta por igualdad. */
    suspend fun getReviewsForDate(companyId: String, date: String): List<BreadAuditReview>

    /** Todas las revisiones de una sucursal en ese día, la más reciente primero. */
    suspend fun getReviewHistory(companyId: String, date: String, branchId: String): List<BreadAuditReview>

    /**
     * Guarda la revisión: una entrada nueva en el historial y el encabezado con la última.
     * El historial no se reescribe: revisar otra vez en la tarde agrega, no pisa.
     */
    suspend fun markReviewed(companyId: String, review: BreadAuditReview): BreadAuditReview
}
