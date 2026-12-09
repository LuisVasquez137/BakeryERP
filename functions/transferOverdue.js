/**
 * Traslado que lleva demasiado en camino sin que la sucursal lo reciba. Lógica pura (sin
 * Firebase) para poder probarla: la usa `transferReminders.js`.
 *
 * Mientras no se recibe, lo que llegó está en el mostrador pero no en el inventario de la
 * tienda: si lo venden, la caja marca sobreventa. La caja insiste cada 30 minutos; al dueño
 * se le avisa solo si a los 2 días de cuando lo tenían que recibir sigue sin recibirse.
 * (31 oct 2026 era a las 2 horas del envío; 20 nov 2026 el dueño lo subió a 2 días porque le
 * llegaban demasiados avisos de traslados que sí se recibían, solo que más tarde.)
 *
 * "Cuando lo tenían que recibir": el día pedido ([forDate], inicio del día) si nació de un
 * pedido, o el envío. Si se envió después del día pedido, cuenta el envío: no se puede recibir
 * antes de que salga.
 */

const { APP_NAME } = require("./brand");
const OVERDUE_AFTER_MS = 2 * 24 * 60 * 60 * 1000;

/** Desde cuándo se espera que lo reciban. 0 = sin fecha (no se avisa). */
function dueAt(transfer) {
  const sentAt = millis(transfer.sentAt);
  if (sentAt <= 0) return 0;
  return Math.max(sentAt, millis(transfer.forDate));
}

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
  const due = dueAt(transfer);
  return due > 0 && now - due >= OVERDUE_AFTER_MS;
}

/** "2 días 3 h", "2 h 15 min". */
function waitedLabel(sentAt, now) {
  const minutes = Math.max(0, Math.floor((now - millis(sentAt)) / 60000));
  const d = Math.floor(minutes / 1440);
  const h = Math.floor((minutes % 1440) / 60);
  const m = minutes % 60;
  if (d > 0) return `${d} ${d === 1 ? "día" : "días"}` + (h > 0 ? ` ${h} h` : "");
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
    createdByUserName: APP_NAME,
    readByUserIds: [],
    createdAt: now,
  };
}

module.exports = { OVERDUE_AFTER_MS, dueAt, isOverdue, waitedLabel, overdueNotification, millis };
