/**
 * Traslado que lleva demasiado en camino sin que la sucursal lo reciba. Lógica pura (sin
 * Firebase) para poder probarla: la usa `transferReminders.js`.
 *
 * Mientras no se recibe, lo que llegó está en el mostrador pero no en el inventario de la
 * tienda: si lo venden, la caja marca sobreventa. La caja insiste cada 30 minutos; si a las
 * 2 horas sigue sin recibirse, se le avisa al dueño (decisión del dueño, 31 oct 2026).
 */

const OVERDUE_AFTER_MS = 2 * 60 * 60 * 1000;

/** Fechas como número, o Timestamp de documentos viejos. */
function millis(value) {
  if (value == null) return 0;
  if (typeof value === "number") return value;
  if (typeof value.toMillis === "function") return value.toMillis();
  const n = Number(value);
  return Number.isFinite(n) ? n : 0;
}

/** ¿Hay que avisar de este traslado? Una sola vez: `overdueNotifiedAt` lo marca. */
function isOverdue(transfer, now) {
  if (!transfer || transfer.status !== "IN_TRANSIT") return false;
  if (millis(transfer.overdueNotifiedAt) > 0) return false;
  const sentAt = millis(transfer.sentAt);
  return sentAt > 0 && now - sentAt >= OVERDUE_AFTER_MS;
}

/** "2 h 15 min". */
function waitedLabel(sentAt, now) {
  const minutes = Math.max(0, Math.floor((now - millis(sentAt)) / 60000));
  const h = Math.floor(minutes / 60);
  const m = minutes % 60;
  return h > 0 ? (m > 0 ? `${h} h ${m} min` : `${h} h`) : `${m} min`;
}

/** El aviso, con la misma forma que escribe la app (`AppNotification.toMap`). */
function overdueNotification(transferId, transfer, now) {
  const folio = String(transferId).slice(-6).toUpperCase();
  const names = Array.isArray(transfer.lineItemNames) ? transfer.lineItemNames : [];
  const what = names.slice(0, 3).join(", ") + (names.length > 3 ? ` y ${names.length - 3} más` : "");
  return {
    type: "STOCK_TRANSFER",
    title: `Traslado sin recibir en ${transfer.destinationBranchName || "la sucursal"}`,
    body: `${folio} de ${transfer.originBranchName || "otra sucursal"} lleva ${waitedLabel(transfer.sentAt, now)} en camino` +
      (what ? ` (${what})` : "") + ". Mientras no lo reciban no está en su inventario.",
    targetBranchIds: transfer.destinationBranchId ? [transfer.destinationBranchId] : [],
    // Al dueño (y a quien lleva la bitácora de cajas), como los demás avisos de control.
    requiredPermission: "VIEW_CASH_AUDIT",
    targetScreen: "STOCK_TRANSFER_DETAIL",
    targetId: transferId,
    createdByUserId: "",
    createdByUserName: "BakeOS",
    readByUserIds: [],
    createdAt: now,
  };
}

module.exports = { OVERDUE_AFTER_MS, isOverdue, waitedLabel, overdueNotification, millis };
