package com.bakery.erp.presentation.employees

import com.bakery.erp.domain.CreditRepository
import com.bakery.erp.model.CreditMovement
import com.bakery.erp.model.CreditMovementType
import com.bakery.erp.model.Employee
import com.bakery.erp.model.PayrollRecord
import com.bakery.erp.model.PayrollStatus
import com.bakery.erp.model.employeeCreditAccountId
import com.bakery.erp.model.payrollCreditMovementId
import com.bakery.erp.util.fmtDate

/**
 * El descuento de "Créditos y adelantos" de una planilla PAGADA baja la deuda de la cuenta.
 * Se escribe con id fijo por planilla: corregir la planilla corrige el mismo renglón en vez
 * de duplicarlo, y devolverla a borrador o borrarla lo quita. Mientras no esté pagada no
 * se descuenta — el dinero todavía no se le retuvo.
 *
 * Un solo camino para la ficha del colaborador y para "Planilla del mes". [employee] solo hace
 * falta cuando hay que crear la cuenta.
 */
internal suspend fun syncPayrollCreditDeduction(
    creditRepository: CreditRepository,
    companyId: String,
    employeeId: String,
    payroll: PayrollRecord,
    employee: suspend () -> Employee?
) {
    val movementId = payrollCreditMovementId(payroll.id)
    if (payroll.status == PayrollStatus.PAID && payroll.advances > 0.0) {
        val emp = employee() ?: return
        val account = creditRepository.ensureEmployeeAccount(companyId, emp)
        creditRepository.setMovement(companyId, CreditMovement(
            id = movementId,
            accountId = account.id,
            accountName = account.name,
            type = CreditMovementType.PAYROLL_DEDUCTION,
            amount = -payroll.advances,
            payrollId = payroll.id,
            description = "Planilla ${payroll.periodStart.fmtDate()} – ${payroll.periodEnd.fmtDate()}",
            createdAt = payroll.paymentDate.takeIf { it > 0 } ?: 0L
        ))
    } else {
        creditRepository.deleteMovement(companyId, employeeCreditAccountId(employeeId), movementId)
    }
}
