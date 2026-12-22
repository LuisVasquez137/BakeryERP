// functions/access/cashPickup.js
//
// Código de 6 números para el "Retiro de administración" del punto de venta: la cajera escoge a
// qué administrador le entrega el efectivo, a ESE administrador le llega el código al teléfono y
// lo escribe en la tablet. Sin el código no se pasa a anotar el monto.
//
// Callables:
//   retiroPedirCodigo      — genera el código y se lo manda al administrador
//   retiroVerificarCodigo  — ¿es el código que se le mandó? Se gasta al acertar
//
// ── Por qué no es un aviso de la campana ────────────────────────────────────
// `companies/{c}/notifications` la lee toda la empresa, también la cuenta de la tablet: el
// código quedaría a la vista de quien tiene que demostrar que se lo dieron. Vive en
// `cashPickupCodes/{uid del administrador}`: las reglas solo dejan leerlo a esa persona (la app
// se lo enseña si el push no suena) y solo el Admin SDK lo escribe. El servidor tampoco le
// devuelve el código a la tablet.
//
// ── Un documento por administrador ──────────────────────────────────────────
// Una persona no puede estar en dos sucursales a la vez: pedir otro código deja sin valor el
// anterior. `solicitudId` amarra el código a la tablet que lo pidió.

const crypto = require("crypto");
const { onCall, HttpsError } = require("firebase-functions/v2/https");
const { getFirestore } = require("firebase-admin/firestore");
const { getMessaging } = require("firebase-admin/messaging");
const { personalDeLaEmpresa } = require("./employeeAccess")._internos;

const OPTS = { region: "us-central1", timeoutSeconds: 30, memory: "256MiB" };
const VIGENCIA_MS = 10 * 60 * 1000;
/** Entre un código y otro para la misma persona: que nadie le llene el teléfono de avisos. */
const ESPERA_MS = 30 * 1000;
const MAX_FALLOS = 5;
const ROLES_ADMINISTRADOR = ["OWNER", "ADMIN"];

const db = () => getFirestore();
const codigoRef = (uid) => db().doc(`cashPickupCodes/${uid}`);

// ── Reglas puras (con pruebas en cashPickup.test.js) ───────────────────────

const nuevoCodigo = () => String(crypto.randomInt(0, 1_000_000)).padStart(6, "0");

/** Administrador con cuenta propia: ni colaborador, ni cuenta de equipo, ni desactivado. */
function puedeRecibirEfectivo(u, companyId) {
  return !!u && u.orgId === companyId && ROLES_ADMINISTRADOR.includes(u.role) &&
    u.isActive !== false && u.isApproved !== false && u.isDeviceAccount !== true;
}

/** ¿La cuenta trabaja en esa sucursal? (mismo criterio que canAccessBranch de las reglas). */
function trabajaEnSucursal(u, branchId) {
  const suyas = Array.isArray(u.branchIds) ? u.branchIds : [];
  return u.role === "OWNER" || suyas.length === 0 || suyas.includes(branchId);
}

/** Segundos que faltan para poder pedir otro código; 0 = ya se puede. */
function segundosDeEspera(guardado, ahora) {
  if (!guardado) return 0;
  return Math.max(0, Math.ceil((Number(guardado.creadoEn || 0) + ESPERA_MS - ahora) / 1000));
}

/** Decide un intento, no escribe. `resultado`: OK | OTRO | VENCIDO | AGOTADO | INCORRECTO. */
function evaluarCodigo(guardado, { solicitudId, companyId, pedidoPor, codigo }, ahora) {
  if (!guardado || guardado.solicitudId !== solicitudId || guardado.companyId !== companyId ||
      guardado.pedidoPor !== pedidoPor || guardado.vigente !== true) {
    return { resultado: "OTRO" };
  }
  if (ahora > Number(guardado.expiresAt || 0)) return { resultado: "VENCIDO" };
  const a = Buffer.from(String(codigo || ""));
  const b = Buffer.from(String(guardado.code || ""));
  if (b.length === 6 && a.length === b.length && crypto.timingSafeEqual(a, b)) return { resultado: "OK" };
  const fallos = Number(guardado.fallos || 0) + 1;
  return { resultado: fallos >= MAX_FALLOS ? "AGOTADO" : "INCORRECTO", fallos, restantes: MAX_FALLOS - fallos };
}

const ERRORES = {
  OTRO: ["failed-precondition", "Ese código ya no vale. Pide uno nuevo."],
  VENCIDO: ["deadline-exceeded", "El código ya venció. Pide uno nuevo."],
  AGOTADO: ["resource-exhausted", "Demasiados intentos. Pide un código nuevo."],
};

// ── Envío ──────────────────────────────────────────────────────────────────

/** Push solo a los aparatos de esa persona. Devuelve a cuántos les llegó. */
async function enviarCodigo(companyId, uid, codigo, donde) {
  const snap = await db().collection(`companies/${companyId}/deviceTokens`).where("userId", "==", uid).get();
  const tokens = [...new Set(snap.docs.map((d) => d.get("token")).filter(Boolean))];
  if (tokens.length === 0) return 0;
  const r = await getMessaging().sendEachForMulticast({
    tokens,
    notification: {
      title: `Código ${codigo}`,
      body: `Para retirar efectivo de ${donde}. Úsalo solo si eres tú quien se lleva el dinero.`,
    },
    data: { type: "CASH_PICKUP_CODE", targetScreen: "NONE", targetId: "" },
    android: {
      priority: "high",
      // Si el teléfono estaba apagado, que no llegue un código ya vencido.
      ttl: VIGENCIA_MS,
      // Mismo tag: el código nuevo reemplaza al anterior en la barra.
      notification: { channelId: "bakeos_pedidos", sound: "default", tag: "codigo_retiro" },
    },
    apns: { payload: { aps: { sound: "default" } } },
  });
  return r.successCount;
}

// ── Callables ──────────────────────────────────────────────────────────────

exports.retiroPedirCodigo = onCall(OPTS, async (request) => {
  const { companyId, adminUserId, sessionId } = request.data || {};
  const user = await personalDeLaEmpresa(request, companyId);
  if (!adminUserId || typeof adminUserId !== "string" || !sessionId || typeof sessionId !== "string") {
    throw new HttpsError("invalid-argument", "Falta el administrador o la caja.");
  }
  const [adminSnap, cajaSnap] = await Promise.all([
    db().doc(`users/${adminUserId}`).get(),
    db().doc(`companies/${companyId}/cashSessions/${sessionId}`).get(),
  ]);
  if (!puedeRecibirEfectivo(adminSnap.data(), companyId)) {
    throw new HttpsError("failed-precondition", "Esa persona no puede recibir efectivo.");
  }
  const caja = cajaSnap.data();
  if (!caja || caja.status !== "OPEN") throw new HttpsError("failed-precondition", "La caja ya no está abierta.");
  if (!trabajaEnSucursal(user, caja.branchId || "")) {
    throw new HttpsError("permission-denied", "Esa caja es de otra sucursal.");
  }

  const donde = [caja.branchName, caja.registerName].filter(Boolean).join(" · ") || "la caja";
  const codigo = nuevoCodigo();
  const solicitudId = crypto.randomUUID();
  const ahora = Date.now();
  const espera = await db().runTransaction(async (tx) => {
    const falta = segundosDeEspera((await tx.get(codigoRef(adminUserId))).data(), ahora);
    if (falta === 0) {
      tx.set(codigoRef(adminUserId), {
        companyId, sessionId, solicitudId,
        code: codigo, place: donde, vigente: true, fallos: 0,
        pedidoPor: user.id, creadoEn: ahora, expiresAt: ahora + VIGENCIA_MS,
      });
    }
    return falta;
  });
  if (espera > 0) {
    throw new HttpsError("resource-exhausted", `Se acaba de mandar un código. Espera ${espera} s para pedir otro.`);
  }

  // Si el push falla el código sigue sirviendo: la app del administrador lo muestra al abrirla.
  const aparatos = await enviarCodigo(companyId, adminUserId, codigo, donde).catch((e) => {
    console.error("No se pudo mandar el push del código de retiro:", e.message);
    return 0;
  });
  return { solicitudId, aparatos };
});

exports.retiroVerificarCodigo = onCall(OPTS, async (request) => {
  const { companyId, adminUserId, solicitudId, codigo } = request.data || {};
  const user = await personalDeLaEmpresa(request, companyId);
  if (!adminUserId || typeof adminUserId !== "string" || !solicitudId) {
    throw new HttpsError("invalid-argument", "Falta el administrador.");
  }
  const ref = codigoRef(adminUserId);
  // El error se lanza DESPUÉS de la transacción: adentro la desharía y el fallo no contaría.
  const r = await db().runTransaction(async (tx) => {
    const res = evaluarCodigo((await tx.get(ref)).data(),
      { solicitudId, companyId, pedidoPor: user.id, codigo }, Date.now());
    if (res.resultado === "OK") tx.update(ref, { vigente: false, code: "" });
    if (res.resultado === "AGOTADO") tx.update(ref, { vigente: false, code: "", fallos: res.fallos });
    if (res.resultado === "INCORRECTO") tx.update(ref, { fallos: res.fallos });
    return res;
  });
  if (r.resultado === "OK") return { ok: true };
  if (r.resultado === "INCORRECTO") {
    throw new HttpsError("permission-denied",
      `Código incorrecto. ${r.restantes === 1 ? "Queda 1 intento" : `Quedan ${r.restantes} intentos`}.`);
  }
  throw new HttpsError(...ERRORES[r.resultado]);
});

// Para las pruebas.
exports._internos = { nuevoCodigo, puedeRecibirEfectivo, trabajaEnSucursal, segundosDeEspera, evaluarCodigo, MAX_FALLOS, VIGENCIA_MS, ESPERA_MS };
