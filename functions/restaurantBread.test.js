const test = require("node:test");
const assert = require("node:assert/strict");
const { breadNeedFor, breadDelta, dishIdsOf } = require("./restaurantBread");

const dishes = {
  chicken: { breadProductIds: ["pirujo"], breadProductNames: ["Pirujo con punta"], breadQuantities: [1] },
  club: { breadProductIds: ["molde", "pirujo"], breadProductNames: ["Pan molde", "Pirujo con punta"], breadQuantities: [3, 1] },
};
const line = (id, qty) => ({ productId: id, productName: id, quantity: qty });

test("cada platillo pide su pan por la cantidad ordenada", () => {
  const need = breadNeedFor([line("chicken", 2), line("club", 1), line("coca", 3)], dishes);
  assert.deepEqual(need, {
    pirujo: { qty: 3, name: "Pirujo con punta" },
    molde: { qty: 3, name: "Pan molde" },
  });
});

test("un platillo sin pan configurado no descuenta nada", () => {
  assert.deepEqual(breadNeedFor([line("coca", 2), { productId: null, quantity: 1 }], dishes), {});
});

test("un reenvío idéntico no vuelve a descontar", () => {
  const need = breadNeedFor([line("chicken", 2)], dishes);
  assert.deepEqual(breadDelta(need, need), {});
});

test("la cuenta corregida descuenta solo la diferencia", () => {
  const before = breadNeedFor([line("chicken", 2)], dishes);
  const after = breadNeedFor([line("chicken", 3)], dishes);
  assert.deepEqual(breadDelta(before, after), { pirujo: { qty: 1, name: "Pirujo con punta" } });
});

test("cancelada antes de recibirse: el pan vuelve", () => {
  const before = breadNeedFor([line("club", 1)], dishes);
  assert.deepEqual(breadDelta(before, {}), {
    molde: { qty: -3, name: "Pan molde" },
    pirujo: { qty: -1, name: "Pirujo con punta" },
  });
});

test("primer envío: todo es delta", () => {
  assert.deepEqual(breadDelta(undefined, { pirujo: { qty: 2, name: "P" } }), { pirujo: { qty: 2, name: "P" } });
});

test("ids de platillo sin repetir y sin vacíos", () => {
  assert.deepEqual(dishIdsOf([line("a", 1), line("a", 2), { productId: null }]), ["a"]);
});

const { breadFromMovements, breadConfigChanged } = require("./restaurantBread");

test("lo ya descontado sale del Kardex: salidas menos devoluciones", () => {
  const applied = breadFromMovements([
    { productId: "pirujo", productName: "Pirujo", quantity: -2 },
    { productId: "pirujo", productName: "Pirujo", quantity: 1 },
    { productId: "molde", productName: "Pan molde", quantity: -3 },
    { productId: "molde", productName: "Pan molde", quantity: 3 },
  ]);
  assert.deepEqual(applied, { pirujo: { qty: 1, name: "Pirujo" } });
});

test("asignar pan después descuenta lo que faltaba, sin repetir lo ya descontado", () => {
  const applied = breadFromMovements([{ productId: "pirujo", productName: "Pirujo con punta", quantity: -1 }]);
  const need = breadNeedFor([line("club", 1)], dishes);
  assert.deepEqual(breadDelta(applied, need), { molde: { qty: 3, name: "Pan molde" } });
});

test("solo cuenta como cambio el pan, no el nombre ni la última vez visto", () => {
  const before = { dishName: "Donas", breadProductIds: [], breadQuantities: [] };
  assert.equal(breadConfigChanged(null, { dishName: "Donas" }), false);
  assert.equal(breadConfigChanged(before, { ...before, dishName: "Donas.", lastSeenAt: 5 }), false);
  assert.equal(breadConfigChanged(before, { ...before, breadProductIds: ["dona"], breadQuantities: [1] }), true);
  assert.equal(
    breadConfigChanged({ breadProductIds: ["dona"], breadQuantities: [1] }, { breadProductIds: ["dona"], breadQuantities: [2] }),
    true
  );
});
