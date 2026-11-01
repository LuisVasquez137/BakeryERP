package com.bakery.erp.domain

import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.Flow
import com.bakery.erp.model.Supplier

interface SupplierRepository {
    suspend fun getSuppliers(companyId: String): List<Supplier>

    /** Proveedores en vivo. Por defecto, una lectura. */
    fun observeSuppliers(companyId: String): Flow<List<Supplier>> = flow { emit(getSuppliers(companyId)) }
    suspend fun addSupplier(companyId: String, supplier: Supplier)
    suspend fun updateSupplier(companyId: String, supplier: Supplier)
    suspend fun deleteSupplier(companyId: String, supplierId: String)
}
