const test = require("node:test");
const assert = require("node:assert/strict");
const { isOverdue, waitedLabel, overdueNotification, OVERDUE_AFTER_MS } = require("./transferOverdue");

const now = 1_000_000_000_000;
const t = (extra) => ({ status: "IN_TRANSIT", sentAt: now - OVERDUE_AFTER_MS, ...extra });

const HOUR = 60 * 60 * 1000;

test("a los 2 días en camino se avisa, a las 2 horas ya no", () => {
  assert.equal(OVERDUE_AFTER_MS, 48 * HOUR);
  assert.equal(isOverdue(t(), now), true);
  assert.equal(isOverdue(t({ sentAt: now - OVERDUE_AFTER_MS + 60000 }), now), false);
  assert.equal(isOverdue(t({ sentAt: now - 2 * HOUR }), now), false);
});

test("si nació de un pedido, cuenta desde el día pedido", () => {
  // Enviado hace 3 días para un día que fue hace 1: todavía no.
  assert.equal(isOverdue(t({ sentAt: now - 72 * HOUR, forDate: now - 24 * HOUR }), now), false);
  assert.equal(isOverdue(t({ sentAt: now - 72 * HOUR, forDate: now - 48 * HOUR }), now), true);
  // Enviado tarde (después del día pedido): cuenta el envío.
  assert.equal(isOverdue(t({ sentAt: now - 24 * HOUR, forDate: now - 96 * HOUR }), now), false);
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
  assert.equal(waitedLabel(now - 51 * 60 * 60000, now), "2 días 3 h");
  assert.equal(waitedLabel(now - 24 * 60 * 60000, now), "1 día");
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
