const test = require("node:test");
const assert = require("node:assert");
const { missingBranches, missingOrdersNotification, nextBakingDay } = require("./orderMissing");

const at = (s) => Date.parse(`${s}-06:00`);
const now = at("2026-12-18T19:30:00"); // viernes
const order = (branch, baked, extra = {}) => ({
  sellingBranchId: branch, sellingBranchName: branch, producingBranchId: "planta", status: "PENDING",
  requestedDate: at(`${baked}T00:00:00`), createdAt: at(`${baked}T20:00:00`) - 24 * 3600e3, ...extra,
});
const history = (b) => ["2026-12-15", "2026-12-16", "2026-12-17", "2026-12-18"].map((d) => order(b, d));
const names = (orders, n = now) => missingBranches(orders, "planta", n).map((b) => b.name);

test("avisa solo a la que pide siempre y hoy no", () => {
  assert.deepEqual(names([...history("Demo"), ...history("Calva"), order("Calva", "2026-12-19")]), ["Demo"]);
});
test("el pedido de mañana hecho desde antes cuenta", () => {
  assert.deepEqual(names([...history("Demo"), order("Demo", "2026-12-19", { createdAt: at("2026-12-16T09:00:00") })]), []);
});
test("sábado espera el pedido del lunes", () => {
  const sat = at("2026-12-19T19:30:00");
  assert.equal(nextBakingDay(sat), "2026-12-21");
  assert.deepEqual(names([...history("Demo"), order("Demo", "2026-12-21")], sat), []);
  assert.deepEqual(names([...history("Demo"), order("Demo", "2026-12-19")], sat), ["Demo"]);
});
test("cancelado, de cliente o de pachería no cuentan como pedido", () => {
  for (const extra of [{ status: "CANCELLED" }, { customerId: "x" }, { productionArea: "PACHERIA" }]) {
    assert.deepEqual(names([...history("Demo"), order("Demo", "2026-12-19", extra)]), ["Demo"]);
  }
});
test("la que casi nunca pide, o pide a otra planta, no recibe aviso", () => {
  assert.deepEqual(names([order("Rara", "2026-12-18")]), []);
  assert.deepEqual(names(history("Demo").map((o) => ({ ...o, producingBranchId: "otra" }))), []);
});
test("un solo aviso, también para la planta", () => {
  const n = missingOrdersNotification([{ id: "a", name: "A" }, { id: "b", name: "B" }], { id: "planta", name: "Bombero" }, now);
  assert.deepEqual(n.targetBranchIds, ["a", "b", "planta"]);
  assert.match(n.body, /No han mandado su pedido: A y B\./);
});
