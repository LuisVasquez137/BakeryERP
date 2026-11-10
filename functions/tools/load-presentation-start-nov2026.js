/**
 * Arranque en UNIDADES de los panes con bolsa/cajita (ver arquitectura/catalogo.md,
 * "Presentaciones de venta"). Correr DESPUÉS de migrate-sale-presentations.js --apply.
 *
 * Números: listas que mandaron las encargadas la noche del 7 nov 2026 (bolsas, cajitas y
 * sueltos, ya convertidos a unidades abajo). No hubo ventas el 8 nov, así que siguen siendo la
 * existencia real. Deja cada existencia IGUAL a lo contado con un AJUSTE de arranque (no
 * merma: no sale en faltantes). Id fijo por sucursal+producto: repetirlo no duplica.
 *
 * Lo que una sucursal no mandó o quedó en duda NO está en la tabla: no se toca.
 *
 * Uso (desde functions/): node tools/load-presentation-start-nov2026.js [--apply]
 */
const fs = require('fs');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const c = db.collection('companies').doc('tiO54slG1n9sk6k2ePCD');
const APPLY = process.argv.includes('--apply');
const REASON = 'Arranque en unidades: conteo de bolsas y cajitas del 7 nov';

const P = {
  hambG: 'e8d47cc6c46e7855e58dc8c2222a8bf9', hambP: 'eaf378e85af527e8a22e88b05241ab06',
  toritoG: 'edfbba5616163114be7975b4ec0f1f0d', toritoP: '0ca5068d47406ce7424c6d374aa4ff90',
  chiq: '150188c555145fbb151b7e608f596a6e', gall: '779fdb82f6ad27b9bc79f7d81c008dda',
  espum: '7a47aec91c77f5a52bd79202ae273920', piedras: '7f78bc04e58b101e2be7abf57eef8415',
  rosquitas: null, // la crea la migración: se busca por nombre
};

// Unidades = bolsas × 5 (+ cajitas × 15, espumillas × 13) + sueltos; piedras: bolsitas × 4.
const TARGETS = {
  'Bombero': { // 5 b hamb G, 1 b hamb P, 3 b torito P, 13 b chiq, 8 b espum, 13 b gall
    hambG: 25, hambP: 5, toritoP: 15, chiq: 65, espum: 40, gall: 65,
  },
  'Calvario': { // gall 89 b + 3 caj, chiq 88 b + 15 caj, espum 57 b, piedras 12 b + 25, rosquitas 5 b
    hambG: 0, hambP: 0, toritoG: 0, toritoP: 0,
    chiq: 88 * 5 + 15 * 15, gall: 89 * 5 + 3 * 15, espum: 57 * 5, piedras: 12 * 4 + 25, rosquitas: 5 * 5,
  },
  'Democracia': { // chiq 37 b + 29 caj, gall 36 b + 28 caj, piedras 13 b + 22
    chiq: 37 * 5 + 29 * 15, gall: 36 * 5 + 28 * 15, piedras: 13 * 4 + 22,
  },
  'Salida De Almolonga': { // 1 b hamb G, 1 b hamb P, 1 b torito G, chiq 9 b, gall 16 b, espum 17 b, 67 piedras
    hambG: 5, hambP: 5, toritoG: 5, toritoP: 0, chiq: 45, gall: 80, espum: 85, piedras: 67, rosquitas: 0,
  },
  'Pacajá': { // chiq 17 b, espum 11 b, piedras 4 b + 13
    hambG: 0, hambP: 0, toritoG: 0, toritoP: 0, chiq: 85, gall: 0, espum: 55, piedras: 4 * 4 + 13, rosquitas: 0,
  },
};

(async () => {
  const products = new Map((await c.collection('products').get()).docs.map((d) => [d.id, d.data()]));
  const rosq = [...products.entries()].find(([, p]) => p.name === 'Rosquitas de panela' && !p.stockFromProductId);
  if (!rosq) throw new Error('Falta "Rosquitas de panela": corre primero la migración con --apply');
  P.rosquitas = rosq[0];
  // La migración ya corrió: el base dice "unidad".
  const notMigrated = Object.values(P).filter((id) => (products.get(id)?.unit || '').toLowerCase() !== 'unidad');
  if (notMigrated.length) throw new Error('La migración no se ha aplicado: ' + notMigrated.map((id) => products.get(id)?.name).join(', '));

  const branches = (await c.collection('branches').get()).docs.map((d) => ({ id: d.id, ...d.data() }));
  const backup = { at: new Date().toISOString(), stocks: {} };
  const plan = [];
  for (const [branchName, t] of Object.entries(TARGETS)) {
    const b = branches.find((x) => x.name === branchName);
    if (!b) throw new Error('No encuentro la sucursal ' + branchName);
    console.log(`\n${branchName}`);
    for (const [key, target] of Object.entries(t)) {
      const productId = P[key];
      const prod = products.get(productId);
      const ref = c.collection('finishedStocks').doc(`${b.id}_${productId}`);
      const snap = await ref.get();
      if (snap.exists) backup.stocks[ref.id] = snap.data();
      const cur = snap.exists ? (snap.get('currentStock') || 0) : 0;
      const delta = target - cur;
      console.log(`  ${prod.name.padEnd(28)} ${String(cur).padStart(5)} → ${String(target).padStart(4)} u.  (${delta >= 0 ? '+' : ''}${delta})`);
      if (delta !== 0) plan.push({ b, productId, prod, target });
    }
  }
  console.log(`\n${plan.length} ajustes.`);
  if (!APPLY) { console.log('Simulación. Para escribir: --apply'); return; }
  const file = `tools/backup_presentation_start_${backup.at.replace(/[:.]/g, '-')}.json`;
  fs.writeFileSync(file, JSON.stringify(backup, null, 1));
  console.log('Respaldo:', file);
  for (const x of plan) await setTo(x);
  console.log('Listo.');
})();

/** Deja la existencia en `target` con un AJUSTE de id fijo (como applyMovementOnce). */
async function setTo({ b, productId, prod, target }) {
  const moveRef = c.collection('finishedMovements').doc(`arranque_pres_${b.id}_${productId}`);
  const stockRef = c.collection('finishedStocks').doc(`${b.id}_${productId}`);
  await db.runTransaction(async (tx) => {
    if ((await tx.get(moveRef)).exists) return;
    const s = await tx.get(stockRef);
    const cur = s.exists ? (s.get('currentStock') || 0) : 0;
    const avg = s.exists ? (s.get('avgUnitCost') || 0) : 0;
    const qty = target - cur;
    if (qty === 0) return;
    const now = Date.now();
    tx.set(stockRef, {
      id: stockRef.id, branchId: b.id, branchName: b.name, productId, productName: prod.name,
      currentStock: target, avgUnitCost: avg, updatedAt: now,
    }, { merge: true });
    tx.set(moveRef, {
      id: moveRef.id, productId, productName: prod.name, branchId: b.id, branchName: b.name,
      type: 'AJUSTE', quantity: qty, unitPriceAtMovement: avg,
      referenceType: 'ADJUSTMENT', referenceId: 'arranque_presentaciones', reason: REASON,
      createdByUserId: 'script', createdByUserName: 'Cambio a presentaciones', createdAt: now,
    });
  });
}
