package com.bakery.erp.presentation.notifications

import com.bakery.erp.model.AppNotification
import com.bakery.erp.model.NotificationType
import kotlin.test.Test
import kotlin.test.assertEquals

/** Los títulos son los que escriben la app y las functions; si cambian, esto avisa. */
class NotificationStyleTest {
    private fun n(type: String, title: String, body: String = "") =
        AppNotification(type = type, title = title, body = body)

    @Test
    fun faltantesEnRojo() {
        assertEquals(NotificationTone.DANGER, n(NotificationType.COUNT_SHORTAGE, "Faltante de Q 80.00 en Bombero").tone())
        assertEquals(NotificationTone.DANGER, n(NotificationType.STOCK_TRANSFER, "Traslado 7KQ2XA llegó incompleto").tone())
        assertEquals(NotificationTone.DANGER, n(NotificationType.STOCK_TRANSFER, "Traslado sin recibir en Pacajá").tone())
        assertEquals(NotificationTone.DANGER, n(NotificationType.DISPATCH_QUANTITY_CHANGED, "⚠ Tu envío de Mañana va incompleto").tone())
        assertEquals(NotificationTone.DANGER, n(NotificationType.BANK_DEPOSIT, "Boleta con diferencia: Q 5.00").tone())
        assertEquals(NotificationTone.DANGER, n(NotificationType.BANK_DEPOSIT, "Depósito sin boleta: Q 500.00").tone())
    }

    @Test
    fun mismoTipoCasoNormal() {
        assertEquals(NotificationTone.WARNING, n(NotificationType.COUNT_SHORTAGE, "Conteo sin cerrar en Bombero").tone())
        assertEquals(NotificationTone.PROGRESS, n(NotificationType.STOCK_TRANSFER, "Traslado en camino de Calvario").tone())
        assertEquals(NotificationTone.WARNING, n(NotificationType.STOCK_TRANSFER, "Tu pedido ABC ya salió de Calvario", "Pan. Va menos de lo pedido: x").tone())
        assertEquals(NotificationTone.PROGRESS, n(NotificationType.STOCK_TRANSFER, "Tu pedido ABC ya salió de Calvario", "Pan").tone())
        assertEquals(NotificationTone.INFO, n(NotificationType.STOCK_TRANSFER, "Pacajá pide para el primer viaje").tone())
        assertEquals(NotificationTone.SUCCESS, n(NotificationType.BANK_DEPOSIT, "Boleta de depósito: Q 500.00").tone())
        assertEquals(NotificationTone.PROGRESS, n(NotificationType.BANK_DEPOSIT, "Salieron Q 500.00 para el banco").tone())
        assertEquals(NotificationTone.WARNING, n(NotificationType.DISPATCH_QUANTITY_CHANGED, "⚠ Tu envío de Mañana lleva de más").tone())
    }

    @Test
    fun tipoDesconocidoEsInfo() {
        assertEquals(NotificationTone.INFO, n("ALGO_NUEVO", "x").tone())
    }
}
