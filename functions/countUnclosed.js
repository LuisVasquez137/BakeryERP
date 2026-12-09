/**
 * Conteo de pan terminado que nadie cerró. Lógica pura (sin Firebase) para poder probarla:
 * la usa `countReminders.js`.
 *
 * Cerrar el conteo es lo que corrige el inventario. Pacajá terminó de contar cuatro noches
 * seguidas (3-6 nov 2026) sin cerrar porque el botón pide la razón de cada faltante, y Bombero
 * dos veces se quedó con el cierre a medias. A los 30 minutos se le avisa al Supervisor (pedido
 * del dueño, 7 nov 2026), una sola vez por conteo.
 */

const { APP_NAME } = require("./brand");
const UNCLOSED_AFTER_MS = 30 * 60 * 1000;
/** Uno abandonado de hace días no avisa: ya lo anula solo el conteo siguiente. */
const IGNORE_OLDER_THAN_MS = 18 * 60 * 60 * 1000;

function millis(value) {
  if (value == null) return 0;
  if (typeof value === "number") return value;
  if (typeof value.toMillis === "function") return value.toMillis();
  const n = Number(value);
  return Number.isFinite(n) ? n : 0;
}

/** Desde cuándo está esperando: el cierre que arrancó y se cortó, o el "Terminé de contar". */
function waitingSince(count) {
  return millis(count.salesWindowUntil) || millis(count.countsLockedAt);
}

function isUnclosed(count, now) {
  if (!count || count.status !== "DRAFT" || count.voidReason) return false;
  if (millis(count.unclosedNotifiedAt) > 0) return false;
  const since = waitingSince(count);
  return since > 0 && now - since >= UNCLOSED_AFTER_MS && now - since < IGNORE_OLDER_THAN_MS;
}

function minutesLabel(since, now) {
  const minutes = Math.max(0, Math.floor((now - since) / 60000));
  const h = Math.floor(minutes / 60);
  const m = minutes % 60;
  return h > 0 ? (m > 0 ? `${h} h ${m} min` : `${h} h`) : `${m} min`;
}

/** El aviso, con la misma forma que escribe la app (`AppNotification.toMap`). */
function unclosedNotification(countId, count, now) {
  const started = millis(count.salesWindowUntil) > 0;
  const who = count.countedByUserName || "La encargada";
  const branch = count.branchName || "la sucursal";
  return {
    type: "COUNT_SHORTAGE",
    title: started ? `Cierre de conteo a medias en ${branch}` : `Conteo sin cerrar en ${branch}`,
    body: started
      ? `${who} empezó a cerrar el conteo hace ${minutesLabel(waitingSince(count), now)} y se cortó. ` +
        "Que lo abra y toque Cerrar otra vez: termina lo que faltó sin repetir nada."
      : `${who} terminó de contar hace ${minutesLabel(waitingSince(count), now)} y no ha cerrado. ` +
        "Mientras no cierre, el inventario no se corrige. Si el botón no se activa, falta la razón de algún faltante.",
    targetBranchIds: count.branchId ? [count.branchId] : [],
    requiredPermission: "VIEW_COUNT_SHORTAGES",
    targetScreen: "BREAD_COUNT",
    targetId: countId,
    createdByUserId: "",
    createdByUserName: APP_NAME,
    readByUserIds: [],
    createdAt: now,
  };
}

module.exports = { UNCLOSED_AFTER_MS, IGNORE_OLDER_THAN_MS, isUnclosed, waitingSince, unclosedNotification, millis };
