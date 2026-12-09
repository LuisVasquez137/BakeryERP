/**
 * Reglas puras de las órdenes del restaurante tomadas en la caja (ver restaurantOrders.js).
 * Sin Firebase: se prueban con `node --test`.
 */

/** Sucursal de Migando → sucursal de ComandaYa, invirtiendo el `branchMap` del puente. */
function externalBranchFor(config, branchId) {
  const map = (config && config.branchMap) || {};
  const found = Object.entries(map).find(([, bakeos]) => bakeos === branchId);
  return found ? found[0] : null;
}

/**
 * ¿La caja de esta empresa y sucursal puede tomar órdenes del restaurante?
 * @returns {string|null} el motivo si no puede.
 */
function cannotTakeOrders(config, companyId, branchId) {
  if (!config || config.enabled === false) return "La conexión con ComandaYa está apagada.";
  if (config.companyId !== companyId) return "Esta empresa no está conectada a ComandaYa.";
  if (config.takeOrdersEnabled === false) return "Tomar órdenes del restaurante está apagado.";
  if (!externalBranchFor(config, branchId)) return "Esta sucursal no tiene restaurante en ComandaYa.";
  return null;
}

const ORDER_ID = /^[A-Za-z0-9]{16,40}$/;

/** Lo que viaja a ComandaYa: solo qué y cuántos. El precio lo pone ComandaYa. */
function sanitizeLines(lines) {
  if (!Array.isArray(lines)) return [];
  return lines.slice(0, 40).map((l) => ({
    dishId: String((l && l.dishId) || "").trim(),
    qty: Number(l && l.qty),
    options: Array.isArray(l && l.options) ? l.options.map((o) => String(o).trim()).filter(Boolean).slice(0, 10) : [],
    note: String((l && l.note) || "").trim().slice(0, 200),
  })).filter((l) => l.dishId && !l.dishId.includes("/"));
}

/**
 * ¿Se puede cancelar la orden desde la caja? Solo mientras su cuenta sigue sin cobrar.
 * Si la cuenta todavía no llegó del puente se pide esperar: cancelar antes dejaría que el
 * aviso de "creada" llegue DESPUÉS del de "cancelada" y la cuenta reaparezca por cobrar.
 * @returns {string|null} el motivo si no se puede.
 */
function cannotCancel(sale) {
  if (!sale) return "La cuenta todavía no llega de ComandaYa. Esperá unos segundos y volvé a intentar.";
  if (sale.source !== "COMANDAYA") return "Esa venta no es del restaurante.";
  if (sale.externalOrigin !== "BAKEOS") return "Esa orden la tomó un mesero: se cancela en ComandaYa.";
  if (sale.status === "CANCELLED") return null; // ya está: reintento
  if (sale.status !== "PENDING_COLLECTION") return "La cuenta ya se cobró: hay que anular la venta.";
  return null;
}

// ── Menú espejo ──────────────────────────────────────────────────────────────

function parseList(json) {
  try {
    const v = JSON.parse(json || "[]");
    return Array.isArray(v) ? v : [];
  } catch (_) {
    return [];
  }
}

/**
 * Aplica lo que mandó ComandaYa sobre el menú guardado. El menú vive en UN documento (una
 * lectura por caja al abrir, no 290): `dishesJson` y `categoriesJson` son texto JSON porque
 * GitLive no lee listas de objetos.
 *
 * @param current { dishesJson, categoriesJson } o null
 * @param payload { kind: 'full'|'dish'|'category', id, entry, dishes, categories }
 * @returns { dishesJson, categoriesJson } o null si el payload no se entiende
 */
function applyMenuPayload(current, payload) {
  let dishes = parseList(current && current.dishesJson);
  let categories = parseList(current && current.categoriesJson);
  const upsert = (list, id, entry) => {
    const rest = list.filter((x) => x.id !== id);
    return entry ? [...rest, { ...entry, id }] : rest;
  };
  if (payload.kind === "full") {
    if (!Array.isArray(payload.dishes) || !Array.isArray(payload.categories)) return null;
    dishes = payload.dishes;
    categories = payload.categories;
  } else if (payload.kind === "dish" && payload.id) {
    dishes = upsert(dishes, String(payload.id), payload.entry || null);
  } else if (payload.kind === "category" && payload.id) {
    categories = upsert(categories, String(payload.id), payload.entry || null);
  } else {
    return null;
  }
  dishes.sort((a, b) => String(a.name || "").localeCompare(String(b.name || ""), "es"));
  return { dishesJson: JSON.stringify(dishes), categoriesJson: JSON.stringify(categories) };
}

module.exports = {
  externalBranchFor, cannotTakeOrders, sanitizeLines, cannotCancel, applyMenuPayload, ORDER_ID,
};
