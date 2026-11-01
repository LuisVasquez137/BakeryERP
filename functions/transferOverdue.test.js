const test = require("node:test");
const assert = require("node:assert/strict");
const { isOverdue, waitedLabel, overdueNotification, OVERDUE_AFTER_MS } = require("./transferOverdue");

const now = 1_000_000_000_000;
const t = (extra) => ({ status: "IN_TRANSIT", sentAt: now - OVERDUE_AFTER_MS, ...extra });

test("a las 2 horas en camino se avisa", () => {
  assert.equal(isOverdue(t(), now), true);
  assert.equal(isOverdue(t({ sentAt: now - OVERDUE_AFTER_MS + 60000 }), now), false);
});

test("solo una vez, y solo si sigue en camino", () => {
  assert.equal(isOverdue(t({ overdueNotifiedAt: now - 1 }), now), false);
  assert.equal(isOverdue(t({ status: "RECEIVED" }), now), false);
  assert.equal(isOverdue(t({ status: "CANCELLED" }), now), false);
  assert.equal(isOverdue(t({ sentAt: 0 }), now), false);
});

test("lee fechas guardadas como Timestamp", () => {
  const ts = { toMillis: () => now - OVERDUE_AFTER_MS - 1 };
  assert.equal(isOverdue(t({ sentAt: ts }), now), true);
});

test("cuánto lleva esperando", () => {
  assert.equal(waitedLabel(now - 135 * 60000, now), "2 h 15 min");
  assert.equal(waitedLabel(now - 120 * 60000, now), "2 h");
  assert.equal(waitedLabel(now - 5 * 60000, now), "5 min");
});

test("el aviso va a la sucursal que recibe, con permiso de bitácora y al detalle", () => {
  const n = overdueNotification("abcdef7kq2xa", {
    destinationBranchId: "b1", destinationBranchName: "Bombero", originBranchName: "Calvario",
    sentAt: now - 130 * 60000, lineItemNames: ["Pan molde", "Rosca", "Bizcocho", "Tostado"],
  }, now);
  assert.deepEqual(n.targetBranchIds, ["b1"]);
  assert.equal(n.requiredPermission, "VIEW_CASH_AUDIT");
  assert.equal(n.targetScreen, "STOCK_TRANSFER_DETAIL");
  assert.equal(n.targetId, "abcdef7kq2xa");
  assert.match(n.title, /Bombero/);
  assert.match(n.body, /^7KQ2XA de Calvario lleva 2 h 10 min en camino \(Pan molde, Rosca, Bizcocho y 1 más\)/);
});
