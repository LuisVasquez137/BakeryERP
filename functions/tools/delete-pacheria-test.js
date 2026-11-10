/**
 * Borra una prueba de pachería de un día: pedidos de paches (pache_*_<día>), su lote, las notas de
 * despacho del lote (solo si siguen DRAFT) y los avisos que los citan. Los insumos que el lote
 * descontó se DEVUELVEN con un movimiento AJUSTE (no se borra el de PRODUCCION: corregir = escribir
 * la diferencia). Solo se devuelve lo que de verdad bajó (balanceBefore - balanceAfter): un insumo
 * que ya estaba en 0 no se infló.
 *
 * No toca nada de panadería: solo docs con productionArea = PACHERIA y id pache_*.
 * Escribe un respaldo JSON antes de cambiar nada.
 *
 * Uso: cd functions && node tools/delete-pacheria-test.js 2026-11-07
 */
const fs = require('fs');
const path = require('path');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const C = 'companies/tiO54slG1n9sk6k2ePCD';
const day = process.argv[2];
if (!/^\d{4}-\d{2}-\d{2}$/.test(day || '')) { console.error('Falta el día (AAAA-MM-DD)'); process.exit(1); }

const dump = async (ref) => {
  const snap = await ref.get();
  return snap.exists ? { path: ref.path, data: snap.data() } : null;
};
const dumpCol = async (col) => (await col.get()).docs.map(d => ({ path: d.ref.path, data: d.data() }));

(async () => {
  const backup = { day, orders: [], lots: [], notes: [], notifications: [], movements: [], stocks: [] };

  const orders = (await db.collection(`${C}/productionOrders`).where('productionArea', '==', 'PACHERIA').get())
    .docs.filter(d => d.id.startsWith('pache_') && d.id.endsWith('_' + day));
  const lots = (await db.collection(`${C}/productionLots`).where('productionArea', '==', 'PACHERIA').get())
    .docs.filter(d => d.id.startsWith('pache_') && d.id.endsWith('_' + day));

  for (const o of orders) backup.orders.push({ ...(await dump(o.ref)), lines: await dumpCol(o.ref.collection('lines')) });
  const notes = [];
  for (const l of lots) {
    backup.lots.push({ ...(await dump(l.ref)), lines: await dumpCol(l.ref.collection('lines')) });
    const ns = (await db.collection(`${C}/dispatchNotes`).where('originBranchId', '==', l.data().producingBranchId).get())
      .docs.filter(n => JSON.stringify(n.data()).includes(l.id));
    for (const n of ns) {
      if (n.data().status !== 'DRAFT') {
        console.error(`La nota ${n.id} (${n.data().destinationBranchName}) ya no está DRAFT (${n.data().status}): no se borra nada.`);
        process.exit(1);
      }
      notes.push(n);
      backup.notes.push({ ...(await dump(n.ref)), lines: await dumpCol(n.ref.collection('lines')) });
    }
  }
  const ids = [...orders.map(o => o.id), ...lots.map(l => l.id), ...notes.map(n => n.id)];
  const notifs = (await db.collection(`${C}/notifications`).get()).docs
    .filter(d => ids.some(id => JSON.stringify(d.data()).includes(id)));
  notifs.forEach(d => backup.notifications.push({ path: d.ref.path, data: d.data() }));

  // Movimientos de insumo que citan el lote.
  const moves = [];
  const ings = await db.collection(`${C}/ingredients`).get();
  for (const ing of ings.docs) {
    for (const m of (await ing.ref.collection('movements').get()).docs) {
      const x = m.data();
      if (x.type === 'PRODUCCION' && lots.some(l => x.reference === l.id)) {
        moves.push({ ing, m, x });
        backup.movements.push({ path: m.ref.path, data: x });
      }
    }
  }
  for (const { ing, x } of moves) backup.stocks.push(await dump(db.doc(`${C}/branchStocks/${x.branchId}_${ing.id}`)));

  const file = path.join(__dirname, `backup_pacheria_prueba_${day}_${new Date().toISOString().replace(/[:.]/g, '-')}.json`);
  fs.writeFileSync(file, JSON.stringify(backup, null, 2));
  console.log('Respaldo:', path.basename(file));
  console.log(`Pedidos ${orders.length}, lotes ${lots.length}, notas ${notes.length}, avisos ${notifs.length}, movimientos ${moves.length}`);

  // 1) Devolver insumos.
  const now = Date.now();
  for (const { ing, x } of moves) {
    const real = (x.balanceBefore ?? 0) - (x.balanceAfter ?? 0);
    const name = ing.data().name;
    if (!(real > 1e-9)) { console.log(`  ${name}: no había bajado (estaba en 0), nada que devolver`); continue; }
    const stockRef = db.doc(`${C}/branchStocks/${x.branchId}_${ing.id}`);
    const before = await db.runTransaction(async (t) => {
      const s = await t.get(stockRef);
      const b = s.exists ? (s.data().currentStock || 0) : 0;
      t.set(stockRef, {
        id: `${x.branchId}_${ing.id}`, branchId: x.branchId, branchName: x.branchName,
        ingredientId: ing.id, ingredientName: name, currentStock: b + real, updatedAt: now
      });
      return b;
    });
    const mRef = ing.ref.collection('movements').doc();
    await mRef.set({
      id: mRef.id, date: now, branchId: x.branchId, branchName: x.branchName,
      createdByUserId: x.createdByUserId, createdByUserName: x.createdByUserName, createdByEmployeeId: '',
      quantity: real, balanceBefore: before, balanceAfter: before + real, type: 'AJUSTE',
      reference: x.reference, notes: 'Reverso de prueba de pachería'
    });
    // Como un ingreso manual de la app: si el insumo lleva lotes FEFO, entra como lote sin fecha.
    const key = `${x.branchId}_${ing.id}`;
    const hasLots = !(await db.collection(`${C}/stockLots`).where('branchIngredientKey', '==', key).limit(1).get()).empty;
    if (hasLots) {
      const lRef = db.collection(`${C}/stockLots`).doc();
      await lRef.set({
        id: lRef.id, ingredientId: ing.id, ingredientName: name, branchId: x.branchId, branchName: x.branchName,
        branchIngredientKey: key, expiryDate: 0, lotCode: '', receivedAt: now,
        initialQuantity: real, remainingQuantity: real, unitCost: 0, purchaseId: '', status: 'ACTIVE'
      });
    }
    console.log(`  ${name}: +${real} (saldo ${before} → ${before + real})${hasLots ? ' + lote FEFO' : ''}`);
  }

  // 2) Borrar documentos (subcolecciones primero).
  const delWithLines = async (ref) => {
    for (const l of (await ref.collection('lines').get()).docs) await l.ref.delete();
    await ref.delete();
  };
  for (const n of notes) { await delWithLines(n.ref); console.log('  nota borrada', n.id); }
  for (const l of lots) { await delWithLines(l.ref); console.log('  lote borrado', l.id); }
  for (const o of orders) { await delWithLines(o.ref); console.log('  pedido borrado', o.id); }
  for (const d of notifs) { await d.ref.delete(); console.log('  aviso borrado', d.id); }
  console.log('Listo.');
})();
