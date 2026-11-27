package com.bakery.erp.presentation.notifications

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Assignment
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.ManageAccounts
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PendingActions
import androidx.compose.material.icons.filled.RemoveShoppingCart
import androidx.compose.material.icons.filled.ReportProblem
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.TrendingDown
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.bakery.erp.model.AppNotification
import com.bakery.erp.model.NotificationType
import com.bakery.erp.ui.theme.BrandColors

/**
 * Qué tan grave es un aviso, para pintarlo de un color en la bandeja (nov 2026, pedido del
 * dueño: "que un faltante se vea en rojo suave"). Lógica pura para poder probarla.
 *
 * - [DANGER]: se perdió algo o alguien tiene que responder (faltante, venta anulada, accidente,
 *   traslado que no llegó, boleta con diferencia).
 * - [WARNING]: control, revisar (caja fuera de horario, forma de pago corregida, oferta nueva).
 * - [PROGRESS]: va en camino / en el horno.
 * - [SUCCESS]: cerró bien (boleta que cuadra).
 * - [INFO]: lo normal del día (pedido recibido, pedido tomado).
 */
enum class NotificationTone { DANGER, WARNING, PROGRESS, SUCCESS, INFO }

/**
 * Algunos tipos cubren casos buenos y malos (un traslado "en camino" y uno "llegó incompleto"
 * son el mismo `STOCK_TRANSFER`). No hay campo de gravedad en el documento, y los avisos viejos
 * tampoco lo tendrían, así que se distingue por el título que escribe la app o el servidor.
 * Si un título cambia, revisar aquí (`NotificationStyleTest` lo cubre).
 */
fun AppNotification.tone(): NotificationTone {
    val t = title.lowercase()
    return when (type) {
        NotificationType.PRODUCT_CANCELLED_MIN_BATCH,
        NotificationType.SALE_VOIDED,
        NotificationType.COUNTER_ACCIDENT -> NotificationTone.DANGER

        NotificationType.COUNT_SHORTAGE ->
            if ("faltante" in t) NotificationTone.DANGER else NotificationTone.WARNING // conteo sin cerrar

        NotificationType.STOCK_TRANSFER -> when {
            "incompleto" in t || "sin recibir" in t -> NotificationTone.DANGER
            "va menos de lo pedido" in body.lowercase() -> NotificationTone.WARNING
            "en camino" in t || "ya salió" in t -> NotificationTone.PROGRESS
            else -> NotificationTone.INFO // una sucursal pide
        }

        NotificationType.BANK_DEPOSIT -> when {
            "diferencia" in t || "sin boleta" in t -> NotificationTone.DANGER
            "boleta" in t -> NotificationTone.SUCCESS
            else -> NotificationTone.PROGRESS // salió el efectivo para el banco
        }

        NotificationType.DISPATCH_QUANTITY_CHANGED ->
            if ("incompleto" in t) NotificationTone.DANGER else NotificationTone.WARNING

        NotificationType.CASH_CLOSE_OUT_OF_SCHEDULE,
        NotificationType.SALE_PAYMENT_CHANGED,
        NotificationType.ADMIN_ACCOUNT_CHARGE,
        NotificationType.PROMOTION_CREATED,
        NotificationType.RESTAURANT_DISH_NEW,
        NotificationType.ORDER_TRAY_ADJUSTED -> NotificationTone.WARNING

        NotificationType.ORDER_IN_PRODUCTION -> NotificationTone.PROGRESS
        else -> NotificationTone.INFO
    }
}

/** Icono del tema del aviso. */
fun AppNotification.icon(): ImageVector = when (type) {
    NotificationType.ORDER_RECEIVED -> Icons.Default.Inbox
    NotificationType.ORDER_IN_LOT -> Icons.Default.Assignment
    NotificationType.ORDER_IN_PRODUCTION -> Icons.Default.LocalFireDepartment
    NotificationType.PRODUCT_CANCELLED_MIN_BATCH -> Icons.Default.Block
    NotificationType.DISPATCH_QUANTITY_CHANGED -> Icons.Default.Inventory2
    NotificationType.CASH_CLOSE_OUT_OF_SCHEDULE -> Icons.Default.Schedule
    NotificationType.SALE_VOIDED -> Icons.Default.RemoveShoppingCart
    NotificationType.SALE_PAYMENT_CHANGED -> Icons.Default.CreditCard
    NotificationType.ADMIN_ACCOUNT_CHARGE -> Icons.Default.ManageAccounts
    NotificationType.BANK_DEPOSIT -> Icons.Default.AccountBalance
    NotificationType.COUNTER_ACCIDENT -> Icons.Default.ReportProblem
    NotificationType.STOCK_TRANSFER -> Icons.Default.LocalShipping
    NotificationType.PROMOTION_CREATED -> Icons.Default.LocalOffer
    NotificationType.COUNT_SHORTAGE ->
        if (tone() == NotificationTone.DANGER) Icons.Default.TrendingDown else Icons.Default.PendingActions
    NotificationType.RESTAURANT_DISH_NEW -> Icons.Default.Restaurant
    else -> Icons.Default.Notifications
}

/** Fondo suave de la tarjeta y color del icono. Ver la paleta en `BrandColors`. */
internal data class ToneColors(val soft: Color, val strong: Color)

internal fun NotificationTone.colors(): ToneColors = when (this) {
    NotificationTone.DANGER -> ToneColors(BrandColors.DangerSoft, BrandColors.Danger)
    // AccentIcon: el naranja para iconos (3:1); nunca como texto.
    NotificationTone.WARNING -> ToneColors(BrandColors.AccentSoft, BrandColors.AccentIcon)
    NotificationTone.PROGRESS -> ToneColors(BrandColors.TealSoft, BrandColors.Teal)
    NotificationTone.SUCCESS -> ToneColors(BrandColors.SuccessSoft, BrandColors.Success)
    NotificationTone.INFO -> ToneColors(BrandColors.PrimaryContainer, BrandColors.Primary)
}
