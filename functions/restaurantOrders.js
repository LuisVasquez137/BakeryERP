/**
 * Órdenes del restaurante (para llevar) tomadas desde la caja de Migando. Hoy solo Sabreopan.
 *
 * El flujo, de punta a punta:
 *   1. La caja arma la orden con el menú espejo (`restaurantMenu/current`) y llama a
 *      `enviarOrdenRestaurante` con un id de orden generado en el teléfono.
 *   2. Esta función la manda a `crearOrdenExterna` (ComandaYa), que la crea en cocina con
 *      precios propios. Es idempotente por id: un reintento no duplica nada.
 *   3. El puente de ComandaYa devuelve la orden como cualquier cuenta del restaurante y
 *      `ingestExternalSale` la deja `PENDING_COLLECTION` en `sales/comandaya_{orderId}`.
 *   4. La caja la mete sola al carrito y se cobra con el cobro de siempre.
 *
 * Así no hay lógica de dinero nueva: el cobro, el pago dividido, la factura, el cuadre y el
 * pan de los platillos son los mismos de cualquier cuenta del restaurante.
 *
 * El menú: ComandaYa avisa cada platillo que cambia (`syncSabreopanMenuDish`) y esto lo
 * guarda en UN documento, para que abrir la caja cueste una lectura y no una por platillo.
 */

const { onRequest, onCall, HttpsError } = require("firebase-functions/v2/https");
const { APP_NAME } = require("./brand");
const { defineSecret } = require("firebase-functions/params");
const { getFirestore } = require("firebase-admin/firestore");

const {
  cannotTakeOrders, externalBranchFor, sanitizeLines, cannotCancel, applyMenuPayload, ORDER_ID,
} = require("./restaurantOrderRules");

/** La misma clave del puente, en las dos direcciones. */
const INGEST_KEY = defineSecret("COMANDAYA_INGEST_KEY");
const CONFIG_PATH = "config/comandayaIntegration";
const REGION = "us-central1";
const COMANDAYA_BASE = "https://us-central1-orderapp-e0c31.cloudfunctions.net";

const db = () => getFirestore();

let configCache = null;
let configCachedAt = 0;
async function loadConfig() {
  if (configCache && Date.now() - configCachedAt < 5 * 60 * 1000) return configCache;
  const snap = await db().doc(CONFIG_PATH).get();
  configCache = snap.exists ? snap.data() : null;
  configCachedAt = Date.now();
  return configCache;
}

// ── Menú espejo (ComandaYa → Migando) ─────────────────────────────────────────

exports.ingestRestaurantMenu = onRequest(
  { secrets: [INGEST_KEY], region: REGION, cors: false },
  async (req, res) => {
    if (req.method !== "POST") return res.status(405).json({ ok: false, error: "Usa POST" });
    if ((req.get("x-bakeos-key") || "") !== INGEST_KEY.value()) {
      return res.status(401).json({ ok: false, error: "No autorizado" });
    }
    const config = await loadConfig();
    if (!config || !config.companyId) return res.status(500).json({ ok: false, error: "Sin configuración" });
    if (config.enabled === false) return res.status(200).json({ ok: true, skipped: "integración apagada" });

    const ref = db().doc(`companies/${config.companyId}/restaurantMenu/current`);
    const payload = req.body || {};
    try {
      const result = await db().runTransaction(async (tx) => {
        const snap = await tx.get(ref);
        const next = applyMenuPayload(snap.exists ? snap.data() : null, payload);
        if (!next) return null;
        const now = Date.now();
        // `version` es lo que la caja compara para saber si su copia en caché sigue al día.
        // Qué sucursales pueden tomar órdenes viaja con el menú: la caja no puede leer la
        // configuración del puente (y no tiene por qué ver la clave ni los ids de ComandaYa).
        const bakeosBranchMap = Object.fromEntries(
          Object.entries(config.branchMap || {}).map(([cy, bk]) => [bk, cy]));
        tx.set(ref, {
          ...next, bakeosBranchMap, takeOrdersEnabled: config.takeOrdersEnabled !== false,
          version: now, updatedAt: now,
        });
        return next;
      });
      if (!result) return res.status(400).json({ ok: false, error: "Payload de menú no reconocido" });
      console.log(`ingestRestaurantMenu: ${payload.kind} ${payload.id || ""}`);
      return res.status(200).json({ ok: true });
    } catch (e) {
      console.error("ingestRestaurantMenu: falló", e);
      return res.status(500).json({ ok: false, error: e.message });
    }
  }
);

// ── Autorización de la caja ──────────────────────────────────────────────────

async function cajeraDeLaEmpresa(request, companyId) {
  if (!request.auth) throw new HttpsError("unauthenticated", "Iniciá sesión.");
  if (!companyId || typeof companyId !== "string") throw new HttpsError("invalid-argument", "Falta la empresa.");
  const snap = await db().doc(`users/${request.auth.uid}`).get();
  const u = snap.exists ? snap.data() : null;
  const habilitado = u && u.isApproved !== false && u.isActive !== false;
  if (!u || u.orgId !== companyId || !habilitado) {
    throw new HttpsError("permission-denied", "No pertenecés a esta empresa.");
  }
  const puede = u.role === "OWNER" || (Array.isArray(u.permissions) && u.permissions.includes("OPERATE_POS"));
  if (!puede) throw new HttpsError("permission-denied", "No tenés permiso para operar la caja.");
  return { id: request.auth.uid, ...u };
}

async function postComandaYa(config, path, body) {
  const url = (config.comandayaBaseUrl || COMANDAYA_BASE) + path;
  const resp = await fetch(url, {
    method: "POST",
    headers: { "Content-Type": "application/json", "x-bakeos-key": INGEST_KEY.value() },
    body: JSON.stringify(body),
    signal: AbortSignal.timeout(20000),
  });
  let data = {};
  try { data = await resp.json(); } catch (_) { /* sin cuerpo */ }
  return { status: resp.status, data };
}

// ── Enviar a cocina ──────────────────────────────────────────────────────────

exports.enviarOrdenRestaurante = onCall(
  { secrets: [INGEST_KEY], region: REGION, timeoutSeconds: 60 },
  async (request) => {
    const d = request.data || {};
    const companyId = String(d.companyId || "");
    const branchId = String(d.branchId || "");
    const orderId = String(d.orderId || "");
    await cajeraDeLaEmpresa(request, companyId);
    if (!ORDER_ID.test(orderId)) throw new HttpsError("invalid-argument", "Id de orden inválido.");

    const config = await loadConfig();
    const motivo = cannotTakeOrders(config, companyId, branchId);
    if (motivo) throw new HttpsError("failed-precondition", motivo);

    const lines = sanitizeLines(d.lines);
    if (lines.length === 0) throw new HttpsError("invalid-argument", "La orden no trae platillos.");

    let r;
    try {
      r = await postComandaYa(config, "/crearOrdenExterna", {
        orderId,
        externalBranchId: externalBranchFor(config, branchId),
        customerName: String(d.customerName || "").slice(0, 60),
        // Lo que ve cocina y la lista de cuentas: quién la tomó (la persona del PIN).
        takenBy: String(d.cashierName || "").slice(0, 60),
        bakeosUserId: request.auth.uid,
        lines,
      });
    } catch (e) {
      console.error(`enviarOrdenRestaurante: ComandaYa no contestó (${orderId})`, e);
      // El id es el mismo en el reintento: si sí llegó, ComandaYa contesta la misma orden.
      throw new HttpsError("unavailable", "ComandaYa no contestó. Volvé a intentar: no se duplica.");
    }
    if (r.status === 409) throw new HttpsError("failed-precondition", r.data.error || "La orden no se pudo armar.");
    if (r.status !== 200 || !r.data.ok) {
      console.error(`enviarOrdenRestaurante: ${orderId} → ${r.status} ${JSON.stringify(r.data)}`);
      throw new HttpsError("internal", r.data.error || `ComandaYa respondió ${r.status}`);
    }
    return {
      orderId,
      saleId: `comandaya_${orderId}`,
      orderNumber: r.data.orderNumber,
      total: r.data.total,
      alreadyExisted: r.data.alreadyExisted === true,
    };
  }
);

// ── Cancelar (cliente se fue sin pagar, o error de la cajera) ────────────────

exports.cancelarOrdenRestaurante = onCall(
  { secrets: [INGEST_KEY], region: REGION, timeoutSeconds: 60 },
  async (request) => {
    const d = request.data || {};
    const companyId = String(d.companyId || "");
    const orderId = String(d.orderId || "");
    const user = await cajeraDeLaEmpresa(request, companyId);
    if (!ORDER_ID.test(orderId)) throw new HttpsError("invalid-argument", "Id de orden inválido.");
    const config = await loadConfig();
    if (!config || config.companyId !== companyId) {
      throw new HttpsError("failed-precondition", "Esta empresa no está conectada a ComandaYa.");
    }

    const saleRef = db().doc(`companies/${companyId}/sales/comandaya_${orderId}`);
    // Se aparta de la lista ANTES de llamar a ComandaYa: con la cuenta fuera de
    // PENDING_COLLECTION ninguna otra caja puede cobrarla mientras se cancela (collectPendingSale
    // exige ese estado). Si ComandaYa falla, vuelve a la lista.
    const prev = await db().runTransaction(async (tx) => {
      const snap = await tx.get(saleRef);
      const sale = snap.exists ? snap.data() : null;
      const motivo = cannotCancel(sale);
      if (motivo) throw new HttpsError("failed-precondition", motivo);
      if (sale.status === "PENDING_COLLECTION") tx.update(saleRef, { status: "CANCELLING" });
      return sale.status;
    });
    if (prev === "CANCELLED") return { ok: true, alreadyCancelled: true };

    const by = String(d.cashierName || user.name || user.displayName || "").slice(0, 60);
    let r;
    try {
      r = await postComandaYa(config, "/cancelarOrdenExterna", {
        orderId, reason: String(d.reason || "").slice(0, 200), by: by ? `${by} (caja ${APP_NAME})` : `Caja ${APP_NAME}`,
      });
    } catch (e) {
      r = { status: 0, data: { error: e.message } };
    }
    if (r.status !== 200 || !r.data.ok) {
      await saleRef.update({ status: "PENDING_COLLECTION" }).catch(() => {});
      console.error(`cancelarOrdenRestaurante: ${orderId} → ${r.status} ${JSON.stringify(r.data)}`);
      throw new HttpsError("unavailable", r.data.error || "ComandaYa no contestó. La cuenta sigue por cobrar.");
    }
    // El puente manda la orden cancelada y `ingestExternalSale` deja la cuenta en CANCELLED,
    // revirtiendo el resumen del día y el pan. Hasta entonces queda CANCELLING (fuera de la lista).
    return { ok: true, kitchenDone: r.data.kitchenDone === true };
  }
);
