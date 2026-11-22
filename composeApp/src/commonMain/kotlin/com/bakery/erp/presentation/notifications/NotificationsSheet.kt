package com.bakery.erp.presentation.notifications

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bakery.erp.model.AppNotification
import com.bakery.erp.model.NotificationType
import com.bakery.erp.model.isReadBy
import kotlin.time.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant
import com.bakery.erp.ui.theme.BrandColors

/**
 * Bandeja de avisos. Los no leídos llevan punto y fondo tenue; al tocar uno se
 * marca leído y navega a donde apunta.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NotificationsSheet(
    notifications: List<AppNotification>,
    currentUserId: String,
    onDismiss: () -> Unit,
    onMarkAllRead: () -> Unit,
    onOpen: (AppNotification) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = BrandColors.Ivory
    ) {
        NotificationsContent(
            notifications = notifications,
            currentUserId = currentUserId,
            onMarkAllRead = onMarkAllRead,
            onOpen = onOpen,
            listModifier = Modifier.heightIn(max = 480.dp)
        )
    }
}

/**
 * La lista de avisos sin el contenedor: la usa la pestaña Avisos del Home (a pantalla
 * completa) y la hoja modal (con alto máximo).
 */
@Composable
internal fun NotificationsContent(
    notifications: List<AppNotification>,
    currentUserId: String,
    onMarkAllRead: () -> Unit,
    onOpen: (AppNotification) -> Unit,
    listModifier: Modifier = Modifier,
    /**
     * Qué se pinta como nuevo. La pestaña Avisos marca todo leído al abrirse (para que el
     * número del botón se limpie) pero sigue resaltando lo que llegó sin ver durante esa visita.
     */
    isUnread: (AppNotification) -> Boolean = { !it.isReadBy(currentUserId) },
    showMarkAllRead: Boolean = true
) {
    Column(modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Avisos",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = BrandColors.Primary
            )
            if (showMarkAllRead && notifications.any { !it.isReadBy(currentUserId) }) {
                TextButton(onClick = onMarkAllRead) {
                    Text("Marcar todo leído", color = BrandColors.Primary)
                }
            }
        }

        if (notifications.isEmpty()) {
            Box(
                Modifier.fillMaxWidth().height(180.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Default.NotificationsNone,
                        contentDescription = null,
                        modifier = Modifier.size(40.dp),
                        tint = MaterialTheme.colorScheme.outline
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "No tienes avisos",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            return@Column
        }

        LazyColumn(modifier = listModifier) {
            items(notifications, key = { it.id }) { notification ->
                val unread = isUnread(notification)
                val colors = notification.tone().colors()
                // El color es el tema del aviso y se queda aunque ya se haya leído (más tenue):
                // lo nuevo se nota por el punto y el título en negrita.
                Surface(
                    color = if (unread) colors.soft else colors.soft.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .clickable { onOpen(notification) }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Box(Modifier.padding(end = 12.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .background(colors.strong, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    notification.icon(),
                                    contentDescription = NotificationType.label(notification.type),
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            if (unread) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .size(11.dp)
                                        .background(Color.White, CircleShape)
                                        .padding(2.dp)
                                        .background(BrandColors.Accent, CircleShape)
                                )
                            }
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                notification.title,
                                fontWeight = if (unread) FontWeight.Bold else FontWeight.Medium,
                                color = BrandColors.Primary,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                notification.body,
                                style = MaterialTheme.typography.bodySmall,
                                color = BrandColors.MutedSlate
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                relativeTime(notification.createdAt),
                                style = MaterialTheme.typography.labelSmall,
                                color = BrandColors.MutedSlate
                            )
                        }
                    }
                }
            }
        }
    }
}

/** "hace 5 min" / "hace 2 h" / "12/08 06:40". */
private fun relativeTime(millis: Long): String {
    if (millis <= 0L) return ""
    return runCatching {
        val now = Clock.System.now().toEpochMilliseconds()
        val diff = now - millis
        when {
            diff < 60_000 -> "hace un momento"
            diff < 3_600_000 -> "hace ${diff / 60_000} min"
            diff < 86_400_000 -> "hace ${diff / 3_600_000} h"
            else -> {
                val ldt = Instant.fromEpochMilliseconds(millis)
                    .toLocalDateTime(TimeZone.currentSystemDefault())
                "${ldt.dayOfMonth.toString().padStart(2, '0')}/" +
                    "${ldt.monthNumber.toString().padStart(2, '0')} " +
                    "${ldt.hour.toString().padStart(2, '0')}:" +
                    ldt.minute.toString().padStart(2, '0')
            }
        }
    }.getOrElse { "" }
}
