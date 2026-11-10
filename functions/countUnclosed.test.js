const test = require("node:test");
const assert = require("node:assert");
const { isUnclosed, unclosedNotification } = require("./countUnclosed");

const MIN = 60 * 1000;
const now = Date.parse("2026-11-07T04:00:00Z");
const base = { status: "DRAFT", branchId: "b1", branchName: "Pacajá", countedByUserName: "Astrid" };

test("terminado hace 30 min sin cerrar avisa", () => {
  assert.ok(isUnclosed({ ...base, countsLockedAt: now - 30 * MIN }, now));
  assert.ok(!isUnclosed({ ...base, countsLockedAt: now - 29 * MIN }, now));
});

test("todavía contando, cerrado, anulado o ya avisado no avisa", () => {
  assert.ok(!isUnclosed({ ...base }, now));
  assert.ok(!isUnclosed({ ...base, status: "CLOSED", countsLockedAt: now - 60 * MIN }, now));
  assert.ok(!isUnclosed({ ...base, voidReason: "x", countsLockedAt: now - 60 * MIN }, now));
  assert.ok(!isUnclosed({ ...base, countsLockedAt: now - 60 * MIN, unclosedNotifiedAt: now - MIN }, now));
});

test("abandonado de días atrás no avisa", () => {
  assert.ok(!isUnclosed({ ...base, countsLockedAt: now - 3 * 24 * 60 * MIN }, now));
});

test("cierre a medias avisa con su propio texto", () => {
  const c = { ...base, countsLockedAt: now - 50 * MIN, salesWindowUntil: now - 40 * MIN };
  assert.ok(isUnclosed(c, now));
  const n = unclosedNotification("abc", c, now);
  assert.match(n.title, /a medias/);
  assert.match(n.body, /40 min/);
  assert.deepStrictEqual(n.targetBranchIds, ["b1"]);
  assert.strictEqual(n.requiredPermission, "VIEW_COUNT_SHORTAGES");
});
