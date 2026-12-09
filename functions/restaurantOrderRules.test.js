// node --test restaurantOrderRules.test.js
const test = require("node:test");
const assert = require("node:assert");
const r = require("./restaurantOrderRules");

const CONFIG = {
  enabled: true, companyId: "orgS",
  branchMap: { CY_DEMO: "bk_demo", CY_BOMB: "bk_bomb" },
};

test("sucursal de ComandaYa a partir de la de Migando", () => {
  assert.strictEqual(r.externalBranchFor(CONFIG, "bk_bomb"), "CY_BOMB");
  assert.strictEqual(r.externalBranchFor(CONFIG, "bk_pacaja"), null);
  assert.strictEqual(r.externalBranchFor(null, "bk_bomb"), null);
});

test("solo la empresa conectada, encendida y con restaurante en la sucursal", () => {
  assert.strictEqual(r.cannotTakeOrders(CONFIG, "orgS", "bk_demo"), null);
  assert.match(r.cannotTakeOrders(CONFIG, "otra", "bk_demo"), /no está conectada/);
  assert.match(r.cannotTakeOrders(CONFIG, "orgS", "bk_pacaja"), /no tiene restaurante/);
  assert.match(r.cannotTakeOrders({ ...CONFIG, enabled: false }, "orgS", "bk_demo"), /apagada/);
  assert.match(r.cannotTakeOrders({ ...CONFIG, takeOrdersEnabled: false }, "orgS", "bk_demo"), /apagado/);
  assert.ok(r.cannotTakeOrders(null, "orgS", "bk_demo"));
});

test("las líneas no llevan precio: solo qué y cuántos", () => {
  const out = r.sanitizeLines([
    { dishId: " pollo ", qty: 2, options: [" Crema ", ""], note: " sin cebolla ", unitPrice: 0.01 },
    { dishId: "../x", qty: 1 },
    { dishId: "", qty: 1 },
  ]);
  assert.deepStrictEqual(out, [{ dishId: "pollo", qty: 2, options: ["Crema"], note: "sin cebolla" }]);
  assert.deepStrictEqual(r.sanitizeLines(null), []);
});

test("cancelar: solo la que tomó la caja y mientras no se cobra", () => {
  const base = { source: "COMANDAYA", externalOrigin: "BAKEOS", status: "PENDING_COLLECTION" };
  assert.strictEqual(r.cannotCancel(base), null);
  assert.strictEqual(r.cannotCancel({ ...base, status: "CANCELLED" }), null);
  assert.match(r.cannotCancel(null), /todavía no llega/);
  assert.match(r.cannotCancel({ ...base, status: "COMPLETED" }), /ya se cobró/);
  assert.match(r.cannotCancel({ ...base, status: "CANCELLING" }), /ya se cobró/);
  assert.match(r.cannotCancel({ ...base, externalOrigin: "" }), /mesero/);
  assert.match(r.cannotCancel({ ...base, source: "POS" }), /no es del restaurante/);
});

test("menú: carga completa, alta, cambio y baja de un platillo", () => {
  let m = r.applyMenuPayload(null, {
    kind: "full",
    dishes: [{ id: "b", name: "Pollo" }, { id: "a", name: "Café" }],
    categories: [{ id: "c1", name: "Bebidas" }],
  });
  assert.deepStrictEqual(JSON.parse(m.dishesJson).map((d) => d.id), ["a", "b"]); // por nombre
  m = r.applyMenuPayload(m, { kind: "dish", id: "b", entry: { name: "Pollo frito", price: 35 } });
  assert.strictEqual(JSON.parse(m.dishesJson).find((d) => d.id === "b").price, 35);
  m = r.applyMenuPayload(m, { kind: "dish", id: "z", entry: { name: "Atol" } });
  assert.strictEqual(JSON.parse(m.dishesJson).length, 3);
  m = r.applyMenuPayload(m, { kind: "dish", id: "a", entry: null });
  assert.deepStrictEqual(JSON.parse(m.dishesJson).map((d) => d.id), ["z", "b"]);
  m = r.applyMenuPayload(m, { kind: "category", id: "c2", entry: { name: "Almuerzos" } });
  assert.strictEqual(JSON.parse(m.categoriesJson).length, 2);
});

test("menú: payload raro no toca nada", () => {
  assert.strictEqual(r.applyMenuPayload(null, { kind: "full" }), null);
  assert.strictEqual(r.applyMenuPayload(null, { kind: "otro" }), null);
  assert.strictEqual(r.applyMenuPayload(null, { kind: "dish" }), null);
  // JSON dañado en el documento: se trata como vacío, no tumba la función.
  const m = r.applyMenuPayload({ dishesJson: "{roto" }, { kind: "dish", id: "a", entry: { name: "x" } });
  assert.strictEqual(JSON.parse(m.dishesJson).length, 1);
});
