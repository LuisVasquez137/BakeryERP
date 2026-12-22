// Pruebas de las reglas puras del código de retiro (sin Firestore). `npm test` desde functions/.
const { test } = require("node:test");
const assert = require("node:assert/strict");
const { _internos: C } = require("./cashPickup");

const T0 = 1_000_000;
const guardado = (over) => ({
  companyId: "c", solicitudId: "s1", pedidoPor: "tablet", code: "048213", vigente: true,
  fallos: 0, creadoEn: T0, expiresAt: T0 + C.VIGENCIA_MS, ...over,
});
const intento = (over) => ({ companyId: "c", solicitudId: "s1", pedidoPor: "tablet", codigo: "048213", ...over });

test("el código siempre tiene 6 números (con ceros a la izquierda)", () => {
  for (let i = 0; i < 500; i++) assert.match(C.nuevoCodigo(), /^\d{6}$/);
});

test("solo recibe un administrador activo, con cuenta propia y de la misma empresa", () => {
  const sindel = { orgId: "c", role: "OWNER", isActive: true };
  assert.ok(C.puedeRecibirEfectivo(sindel, "c")); // sin isApproved: doc viejo del dueño
  assert.ok(C.puedeRecibirEfectivo({ ...sindel, role: "ADMIN" }, "c"));
  for (const malo of [undefined, { ...sindel, role: "EMPLOYEE" }, { ...sindel, orgId: "otra" },
    { ...sindel, isActive: false }, { ...sindel, isApproved: false }, { ...sindel, isDeviceAccount: true }]) {
    assert.equal(C.puedeRecibirEfectivo(malo, "c"), false);
  }
});

test("la tablet solo pide código para cajas de sus sucursales", () => {
  assert.ok(C.trabajaEnSucursal({ role: "EMPLOYEE", branchIds: ["b1"] }, "b1"));
  assert.ok(C.trabajaEnSucursal({ role: "EMPLOYEE", branchIds: [] }, "b1"));
  assert.ok(C.trabajaEnSucursal({ role: "OWNER", branchIds: ["b2"] }, "b1"));
  assert.equal(C.trabajaEnSucursal({ role: "EMPLOYEE", branchIds: ["b2"] }, "b1"), false);
});

test("hay que esperar entre un código y otro", () => {
  assert.equal(C.segundosDeEspera(undefined, T0), 0);
  assert.equal(C.segundosDeEspera(guardado(), T0 + 10_000), 20);
  assert.equal(C.segundosDeEspera(guardado(), T0 + C.ESPERA_MS), 0);
});

test("acierta solo con el código, la solicitud y la tablet correctos", () => {
  assert.equal(C.evaluarCodigo(guardado(), intento(), T0).resultado, "OK");
  for (const otro of [{ solicitudId: "s0" }, { companyId: "x" }, { pedidoPor: "otra" }]) {
    assert.equal(C.evaluarCodigo(guardado(), intento(otro), T0).resultado, "OTRO");
  }
  assert.equal(C.evaluarCodigo(undefined, intento(), T0).resultado, "OTRO");
});

test("ya usado o vencido no vale, ni con el código correcto ni con uno vacío", () => {
  assert.equal(C.evaluarCodigo(guardado({ vigente: false, code: "" }), intento({ codigo: "" }), T0).resultado, "OTRO");
  assert.equal(C.evaluarCodigo(guardado({ code: "" }), intento({ codigo: "" }), T0).resultado, "INCORRECTO");
  assert.equal(C.evaluarCodigo(guardado(), intento(), T0 + C.VIGENCIA_MS + 1).resultado, "VENCIDO");
});

test("al quinto fallo el código se quema", () => {
  const mal = intento({ codigo: "111111" });
  assert.deepEqual(C.evaluarCodigo(guardado(), mal, T0), { resultado: "INCORRECTO", fallos: 1, restantes: 4 });
  assert.equal(C.evaluarCodigo(guardado({ fallos: C.MAX_FALLOS - 1 }), mal, T0).resultado, "AGOTADO");
});
