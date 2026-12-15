// Auditoría de productos Sabropan, segunda tanda (11 dic 2026). Decisiones del dueño:
//  - Yoplait: NO se unen.
//  - "Jigo De Naranja Con Pulpa Sula" y "Jugo De Naranja Sula" son el mismo: se queda el que tiene
//    código de barras y existencia, con el nombre bien escrito.
//  - "Chuleta Inyectada" es suministro de operación (cocina), no materia prima.
//  - Coca Cola Zero (300 y 355) es botella desechable.
//  - El insumo "Carnicería El Shadai" es un proveedor: se desactiva.
// Uso: node tools/fix-sabropan-products-2-2026-12-11.js [--apply]
const { initializeApp } = require('firebase-admin/app');
const { getFirestore, FieldValue } = require('firebase-admin/firestore');
const fs = require('fs');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const c = db.collection('companies').doc('tiO54slG1n9sk6k2ePCD');
const APPLY = process.argv.includes('--apply');
const REF = 'fix_productos_2026_12_11b';
const now = Date.now();

const KEEP = '862bbe49c25a1eda472d28dad6d7f1e0'; // Jigo De Naranja Con Pulpa Sula (código + existencia)
const DROP = 'b53021f71e5b51437562df385b01c97a'; // Jugo De Naranja Sula
const KEEP_NAME = 'Jugo De Naranja Sula';
const RENAMES = {
  'Coca cola  cero 355 ml': 'Coca Cola Zero botella desechable 355 ml',
  'Coca cola  Zero 300 Ml': 'Coca Cola Zero botella desechable 300 ml',
};
const CHULETA_INY = 'c5d7dd6e0b5426c7b2131e86fea513b7';
const SHADAI = '93a77af77e2b161cfa197dd637603db2';

(async () => {
  const products = Object.fromEntries((await c.collection('products').get()).docs.map(d => [d.id, d.data()]));
  const backup = { at: new Date(now).toISOString(), products: {}, stocks: {}, ingredients: {}, groups: {} };
  const writes = [], moves = [];

  // Jugo Sula
  const kp = products[KEEP], drop = products[DROP];
  backup.products[KEEP] = kp; backup.products[DROP] = drop;
  if (drop.active !== false) {
    console.log(`UNIR "${drop.name}" → "${kp.name}" (queda como "${KEEP_NAME}")`);
    writes.push([c.collection('products').doc(KEEP), { name: KEEP_NAME, updatedAt: now }]);
    writes.push([c.collection('products').doc(DROP), { active: false, name: drop.name + ' (unido)', barcode: '', updatedAt: now }]);
    const stocks = (await c.collection('finishedStocks').where('productId', '==', DROP).get()).docs.map(d => d.data());
    stocks.filter(s => Math.abs(s.currentStock || 0) > 1e-9).forEach(s => {
      backup.stocks[s.id] = s;
      console.log(`   pasar ${s.currentStock} en ${s.branchName}`);
      moves.push({ id: `${REF}_out_${s.branchId}`, productId: DROP, productName: drop.name, qty: -s.currentStock, s, reason: `Unido a "${KEEP_NAME}" (producto repetido)` });
      moves.push({ id: `${REF}_in_${s.branchId}`, productId: KEEP, productName: KEEP_NAME, qty: s.currentStock, s, reason: `Unido desde "${drop.name}" repetido` });
    });
    const groups = (await c.collection('saleQuickGroups').get()).docs.filter(g => (g.get('productIds') || []).includes(DROP));
    groups.forEach(g => { backup.groups[g.id] = g.data(); console.log(`   quitar del grupo POS "${g.get('name')}"`); writes.push([g.ref, { productIds: FieldValue.arrayRemove(DROP) }]); });
    const branches = (await c.collection('branches').get()).docs.filter(b => (b.get('assignedProductIds') || []).includes(DROP));
    branches.forEach(b => writes.push([b.ref, { assignedProductIds: FieldValue.arrayRemove(DROP) }]));
  } else console.log('Jugo Sula ya unido');

  for (const [from, to] of Object.entries(RENAMES)) {
    const p = Object.values(products).find(x => x.name === from);
    if (!p) { console.log('Ya renombrado o no existe:', from); continue; }
    backup.products[p.id] = p;
    console.log(`RENOMBRAR "${from}" → "${to}"`);
    writes.push([c.collection('products').doc(p.id), { name: to, updatedAt: now }]);
  }

  // ¿Alguna receta o preparación usa los dos insumos que se tocan?
  const uses = {};
  for (const col of ['recipes', 'preparations']) {
    for (const r of (await c.collection(col).get()).docs) {
      for (const sub of ['components', 'ingredients']) {
        (await r.ref.collection(sub).get()).docs.forEach(d => {
          const id = d.get('ingredientId');
          if (id === CHULETA_INY || id === SHADAI) (uses[id] = uses[id] || []).push(`${col}:${r.get('name')}`);
        });
      }
    }
  }
  const iny = (await c.collection('ingredients').doc(CHULETA_INY).get()).data();
  const sha = (await c.collection('ingredients').doc(SHADAI).get()).data();
  backup.ingredients[CHULETA_INY] = iny; backup.ingredients[SHADAI] = sha;
  console.log(`"${iny.name}": ${iny.usage} → SUPPLY · usado en: ${(uses[CHULETA_INY] || []).join(', ') || 'ninguna receta'}`);
  writes.push([c.collection('ingredients').doc(CHULETA_INY), { usage: 'SUPPLY', category: 'Comestibles (cocina y cafetería)', updatedAt: now }]);
  console.log(`"${sha.name}": desactivar · usado en: ${(uses[SHADAI] || []).join(', ') || 'ninguna receta'}`);
  writes.push([c.collection('ingredients').doc(SHADAI), { active: false, updatedAt: now }]);

  const file = `tools/backup_productos_sabropan_2_${backup.at.replace(/[:.]/g, '-')}.json`;
  fs.writeFileSync(file, JSON.stringify(backup, null, 1));
  console.log(`\nRespaldo: ${file} · ${writes.length} escrituras + ${moves.length} movimientos`);
  if (!APPLY) { console.log('Simulación. Para escribir: --apply'); return; }
  const b = db.batch();
  writes.forEach(([ref, data]) => b.set(ref, data, { merge: true }));
  await b.commit();
  for (const mv of moves) await applyOnce(mv);
  console.log('Listo.');
})();

/** Igual que FirebaseFinishedStockRepository.applyMovementOnce: id fijo, stock y Kardex juntos. */
async function applyOnce(mv) {
  const moveRef = c.collection('finishedMovements').doc(mv.id);
  const stockRef = c.collection('finishedStocks').doc(`${mv.s.branchId}_${mv.productId}`);
  const cost = mv.s.avgUnitCost || 0;
  await db.runTransaction(async (tx) => {
    if ((await tx.get(moveRef)).exists) return;
    const s = await tx.get(stockRef);
    const cur = s.exists ? (s.get('currentStock') || 0) : 0;
    const avg = s.exists ? (s.get('avgUnitCost') || 0) : 0;
    const next = cur + mv.qty;
    const newAvg = mv.qty > 0 ? (next > 0 ? (cur * avg + mv.qty * cost) / next : cost) : avg;
    const t = Date.now();
    tx.set(stockRef, { id: stockRef.id, branchId: mv.s.branchId, branchName: mv.s.branchName, productId: mv.productId,
      productName: mv.productName, currentStock: next, avgUnitCost: newAvg, updatedAt: t }, { merge: true });
    tx.set(moveRef, { id: mv.id, productId: mv.productId, productName: mv.productName, branchId: mv.s.branchId,
      branchName: mv.s.branchName, type: 'AJUSTE', quantity: mv.qty, unitPriceAtMovement: cost,
      referenceType: 'ADJUSTMENT', referenceId: REF, reason: mv.reason,
      createdByUserId: 'system', createdByUserName: 'Auditoría de productos 11 dic', createdAt: t });
  });
}
