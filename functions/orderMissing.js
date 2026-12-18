/**
 * Qué sucursales no han mandado su pedido de pan a la planta. Lógica pura (sin Firebase) para
 * poder probarla: la usa `orderReminders.js`.
 *
 * El último pedido llega 47 minutos después del primero y la encargada de la planta no puede
 * armar los lotes hasta tenerlos todos (pedido del dueño, 18 dic 2026).
 */

const { APP_NAME } = require("./brand");

/**
 * Cuánto se mira hacia atrás para saber quién pide todos los días. Nadie lo configura: una
 * sucursal nueva entra sola a los pocos días y una que deja de pedir sale sola.
 */
const HISTORY_MS = 14 * 24 * 60 * 60 * 1000;
/** Días distintos con pedido, dentro de ese tiempo, para contar como cliente de todos los días. */
const MIN_DAYS = 3;
const DAY_MS = 24 * 60 * 60 * 1000;
/** Guatemala no cambia de hora. */
const OFFSET_MS = 6 * 60 * 60 * 1000;

function millis(value) {
  if (value == null) return 0;
  if (typeof value === "number") return value;
  if (typeof value.toMillis === "function") return value.toMillis();
  const n = Number(value);
  return Number.isFinite(n) ? n : 0;
}

/** Día calendario en Guatemala: "2026-12-18". */
function dayKey(ms) {
  return new Date(ms - OFFSET_MS).toISOString().slice(0, 10);
}

/** El día que se hornea lo que se pide hoy: mañana, o lunes si mañana es domingo. */
function nextBakingDay(now) {
  const tomorrow = now + DAY_MS;
  const isSunday = new Date(tomorrow - OFFSET_MS).getUTCDay() === 0;
  return dayKey(isSunday ? tomorrow + DAY_MS : tomorrow);
}

/** Pedido de pan de una sucursal: no cancelado, ni de cliente, ni de otra área (pachería). */
function isBranchOrder(o) {
  return !!o && o.status !== "CANCELLED" && !o.customerId && !o.productionArea && !!o.sellingBranchId;
}

/**
 * @param orders pedidos creados en los últimos [HISTORY_MS]
 * @return [{ id, name }] de las que piden casi a diario a esa planta y hoy no lo han hecho
 */
function missingBranches(orders, plantId, now) {
  const target = nextBakingDay(now);
  const today = dayKey(now);
  const byBranch = new Map();
  for (const o of orders) {
    if (!isBranchOrder(o) || o.producingBranchId !== plantId) continue;
    const b = byBranch.get(o.sellingBranchId) || { id: o.sellingBranchId, name: "", days: new Set(), done: false };
    b.name = o.sellingBranchName || b.name;
    const baked = dayKey(millis(o.requestedDate));
    if (baked < target) b.days.add(baked);
    // También cuenta lo mandado hoy para otro día: en feriado se pide para después.
    if (baked === target || (dayKey(millis(o.createdAt)) === today && baked > today)) b.done = true;
    byBranch.set(o.sellingBranchId, b);
  }
  return [...byBranch.values()]
    .filter((b) => b.days.size >= MIN_DAYS && !b.done)
    .map(({ id, name }) => ({ id, name }))
    .sort((a, b) => a.name.localeCompare(b.name));
}

/**
 * Un solo aviso con todas las que faltan, no uno por sucursal: a la encargada de la planta le
 * dice a quién esperar y al dueño no le suenan cinco.
 */
function missingOrdersNotification(missing, plant, now) {
  const names = missing.map((b) => b.name);
  const list = names.length > 1 ? `${names.slice(0, -1).join(", ")} y ${names[names.length - 1]}` : names[0];
  return {
    type: "ORDER_MISSING",
    title: `Falta el pedido de pan a ${plant.name}`,
    body: `${names.length > 1 ? "No han" : "No ha"} mandado su pedido: ${list}. ` +
      "La planta lo necesita para empezar a producir.",
    targetBranchIds: [...new Set([...missing.map((b) => b.id), plant.id])],
    requiredPermission: "SEND_PRODUCTION_ORDER",
    targetScreen: "PRODUCTION_ORDER_LIST",
    targetId: "",
    createdByUserId: "",
    createdByUserName: APP_NAME,
    readByUserIds: [],
    createdAt: now,
  };
}

module.exports = { HISTORY_MS, MIN_DAYS, dayKey, nextBakingDay, missingBranches, missingOrdersNotification };
