package com.bakery.erp.model

import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PosRemindersTest {
    private val tz = TimeZone.of("America/Guatemala")
    private fun at(day: Int, hour: Int, minute: Int = 0): Long =
        LocalDateTime(2026, 10, day, hour, minute).toInstant(tz).toEpochMilliseconds()
    private val now = at(31, 9, 0)

    private fun deposit(id: String, branch: String, pickup: String = "", deliveryAt: Long = at(31, 16), orderId: String = "") =
        CustomerDeposit(
            id = id, folio = "ANT-$id", customerName = "Cliente $id", description = "Pastel",
            deliveryAt = deliveryAt, branchId = branch, branchName = branch, pickupBranchId = pickup,
            pickupBranchName = pickup, amount = 100.0, customerOrderId = orderId
        )

    private fun order(id: String, branch: String, day: Int, time: String = "", status: String = CustomerOrderStatus.CONFIRMED,
                      type: String = CustomerOrderType.CAKE) =
        CustomerOrder(
            id = id, type = type, status = status, customerName = "Pedido $id", deliveryBranchId = branch,
            deliveryDate = LocalDateTime(2026, 10, day, 0, 0).toInstant(tz).toEpochMilliseconds(),
            deliveryTime = time, totalAmount = 250.0, balanceAmount = 250.0
        )

    @Test
    fun soloLosQueSeRecogenEnLaSucursal() {
        val list = buildPickupReminders(
            listOf(
                deposit("1", "bombero"),
                deposit("2", "democracia"),
                deposit("3", "democracia", pickup = "bombero"),
                deposit("4", "bombero", pickup = "democracia")
            ), emptyList(), "bombero", now, tz
        )
        assertEquals(listOf("dep:1", "dep:3"), list.map { it.key }.sorted())
        assertEquals("democracia", list.first { it.key == "dep:3" }.leftAtBranchName)
    }

    @Test
    fun pedidoConAnticipoSaleUnaSolaVez() {
        val list = buildPickupReminders(
            listOf(deposit("1", "bombero", orderId = "o1")),
            listOf(order("o1", "bombero", 31, "16:00"), order("o2", "bombero", 31, "10:30 AM")),
            "bombero", now, tz
        )
        assertEquals(listOf("ord:o2", "dep:1"), list.map { it.key })
        val o2 = list.first()
        assertEquals("", o2.depositFolio)
        assertEquals(250.0, o2.balanceDue)
        assertEquals(at(31, 10, 30), o2.dueAt)
    }

    @Test
    fun pedidosFueraDeLoQueSeRecuerda() {
        val list = buildPickupReminders(
            emptyList(),
            listOf(
                order("viejo", "bombero", 20),
                order("entregado", "bombero", 31, status = CustomerOrderStatus.DELIVERED),
                order("cancelado", "bombero", 31, status = CustomerOrderStatus.CANCELLED),
                order("revendedor", "bombero", 31, type = CustomerOrderType.RESELLER),
                order("otra", "democracia", 31),
                order("reciente", "bombero", 26)
            ),
            "bombero", now, tz
        )
        assertEquals(listOf("ord:reciente"), list.map { it.key })
    }

    @Test
    fun urgenciaSegunLaHora() {
        fun r(dueAt: Long, hasTime: Boolean = true) = PickupReminder("k", "c", what = "x", dueAt = dueAt, hasTime = hasTime)
        assertEquals(PickupUrgency.TODAY, pickupUrgency(r(at(31, 16)), now, tz))
        assertEquals(PickupUrgency.SOON, pickupUrgency(r(at(31, 9, 45)), now, tz))
        assertEquals(PickupUrgency.OVERDUE, pickupUrgency(r(at(31, 8, 59)), now, tz))
        assertEquals(PickupUrgency.OVERDUE, pickupUrgency(r(at(29, 13)), now, tz))
        assertEquals(PickupUrgency.TOMORROW, pickupUrgency(r(at(31, 9) + 24 * 3_600_000L), now, tz))
        assertEquals(PickupUrgency.NO_DATE, pickupUrgency(r(0L), now, tz))
        // Sin hora: es "hoy" todo el día, no se atrasa a medianoche del mismo día.
        assertEquals(PickupUrgency.TODAY, pickupUrgency(r(at(31, 0), hasTime = false), now, tz))
    }

    @Test
    fun horaEnTextoLibre() {
        assertEquals(LocalTime(10, 0), parseDeliveryTime("10:00"))
        assertEquals(LocalTime(14, 30), parseDeliveryTime("14:30"))
        assertEquals(LocalTime(16, 30), parseDeliveryTime("4:30 PM"))
        assertEquals(LocalTime(10, 0), parseDeliveryTime("10 am"))
        assertEquals(LocalTime(16, 0), parseDeliveryTime("4 p.m."))
        assertEquals(LocalTime(0, 15), parseDeliveryTime("12:15 am"))
        assertEquals(LocalTime(12, 0), parseDeliveryTime("12 pm"))
        assertNull(parseDeliveryTime(""))
        assertNull(parseDeliveryTime("en la tarde"))
        assertNull(parseDeliveryTime("25:00"))
    }

    @Test
    fun resumenDeLaFranja() {
        val list = listOf(
            PickupReminder("a", "c", what = "x", dueAt = at(30, 10), hasTime = true),
            PickupReminder("b", "c", what = "x", dueAt = at(31, 16), hasTime = true),
            PickupReminder("c", "c", what = "x", dueAt = at(31, 9, 30), hasTime = true)
        )
        assertEquals("Encargos: 1 atrasado · 2 hoy", pickupStripSummary(list, now, tz))
    }

    @Test
    fun trasladoVuelveAAvisarALosTreintaMinutos() {
        val t = listOf(StockTransfer(id = "t1", status = StockTransferStatus.IN_TRANSIT))
        assertTrue(transferNagDue(t, emptyMap(), now))
        assertFalse(transferNagDue(t, mapOf("t1" to now - 29 * 60_000L), now))
        assertTrue(transferNagDue(t, mapOf("t1" to now - 30 * 60_000L), now))
        // Uno nuevo avisa aunque del otro se haya avisado hace poco.
        val two = t + StockTransfer(id = "t2", status = StockTransferStatus.IN_TRANSIT)
        assertTrue(transferNagDue(two, mapOf("t1" to now), now))
        assertFalse(transferNagDue(emptyList(), emptyMap(), now))
    }
}
