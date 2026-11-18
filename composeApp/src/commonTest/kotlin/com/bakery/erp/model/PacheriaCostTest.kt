package com.bakery.erp.model

import com.bakery.erp.domain.pacheriaMonthCost
import com.bakery.erp.domain.plantExpenses
import com.bakery.erp.domain.plantPayroll
import com.bakery.erp.domain.workedDaysOf
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn

/** Costo de la pachería: gas del cilindro repartido, luz fija y pacheras por día (12 nov 2026). */
class PacheriaCostTest {

    private fun near(expected: Double, actual: Double?) =
        assertTrue(actual != null && abs(expected - actual) < 1e-6, "esperado $expected, salió $actual")

    private val bombero = Branch(
        id = "b", name = "Bombero",
        capabilities = listOf(BranchCapability.CAN_PRODUCE, BranchCapability.CAN_SELL)
    )
    private val split = BranchCostSplit(
        branchId = "b", gasPlantPercent = 60.0, gasPacheriaPercent = 15.0, gasRestaurantPercent = 25.0,
        pacheriaPowerMonthly = 60.0
    )
    private val gas = Expense(id = "g", branchId = "b", name = "Gas", amount = 2375.0, category = ExpenseCategory.TRANSPORTE)
    private val luz = Expense(id = "l", branchId = "b", name = "Luz", amount = 1000.0)

    @Test
    fun gasDeCocinaNoEsGasolina() {
        assertTrue(gas.isCookingGas)
        assertTrue(gas.copy(name = "Gas propano").isCookingGas)
        assertFalse(gas.copy(name = "Gasolina camión").isCookingGas)
        assertFalse(gas.copy(costCenter = CostCenter.GENERAL).isCookingGas)
        // Con la categoría, el nombre ya no importa.
        assertTrue(gas.copy(name = "Tanque GLP", category = ExpenseCategory.GAS).isCookingGas)
        assertFalse(gas.copy(name = "Tanque GLP").isCookingGas)
    }

    @Test
    fun elPanSoloCargaSuParteDelGasYPierdeLaLuzDeLaPacheria() {
        val sinReparto = plantExpenses(listOf(gas, luz), mapOf("b" to bombero))
        near(3375.0, sinReparto["b"])
        val conReparto = plantExpenses(listOf(gas, luz), mapOf("b" to bombero), mapOf("b" to split))
        // 60% del gas + luz − la luz de la pachería.
        near(2375.0 * 0.6 + 1000.0 - 60.0, conReparto["b"])
    }

    @Test
    fun pacherasPorDiaSeRepartenEntrePaches() {
        val milvia = Employee(id = "m", name = "Milvia", branchId = "b", costCenter = CostCenter.PACHERIA,
            paymentType = "Jornal", baseSalary = 275.0, workedDays = 8.0)
        val sinMarcar = milvia.copy(id = "y", name = "Yomara", baseSalary = 225.0, workedDays = 0.0)
        val panadero = Employee(id = "p", name = "Panadero", branchId = "b", baseSalary = 3000.0)
        // Las pacheras no entran a la planilla del pan.
        near(3000.0, plantPayroll(listOf(milvia, panadero), emptyList(), mapOf("b" to bombero))["b"]?.amount)

        val p = pacheriaMonthCost(bombero, listOf(gas, luz), listOf(milvia, sinMarcar, panadero), emptyList(), split, 3000.0)
        near(275.0 * 8, p.payroll)
        near(2375.0 * 0.15, p.gas)
        near(60.0, p.power)
        assertEquals(listOf("Yomara"), p.dailyWithoutDays)
        near((2200.0 + 356.25 + 60.0) / 3000.0, p.ratePerPache)

        // Paches sin lote de noviembre: cuentan solo cuando los datos son de noviembre.
        val conManual = split.copy(manualPaches = 725.0, manualPachesPeriod = "2026-11")
        near(3725.0, pacheriaMonthCost(bombero, listOf(gas), listOf(milvia), emptyList(), conManual, 3000.0, "2026-11").equivalentPaches)
        near(3000.0, pacheriaMonthCost(bombero, listOf(gas), listOf(milvia), emptyList(), conManual, 3000.0, "2026-12").equivalentPaches)
    }

    @Test
    fun diasMarcadosCuentanUnaVezPorDia() {
        val tz = TimeZone.UTC
        fun at(d: Int, h: Long = 0) = LocalDate(2026, 11, d).atStartOfDayIn(tz).toEpochMilliseconds() + h * 3_600_000
        val records = listOf(
            AttendanceRecord(id = "1", date = at(4, 7)),
            AttendanceRecord(id = "2", date = at(4, 15)),          // turno mixto: mismo día
            AttendanceRecord(id = "3", date = at(6), type = AttendanceType.HALF_DAY),
            AttendanceRecord(id = "4", date = at(11), type = AttendanceType.ABSENT)
        )
        near(1.5, workedDaysOf(records, tz))
    }

    @Test
    fun jornalYaNoEsSemanal() {
        assertEquals(PayFrequency.DAILY, PayFrequency.of("Jornal"))
        assertEquals(PayFrequency.WEEKLY, PayFrequency.of("Semanal"))
    }
}
