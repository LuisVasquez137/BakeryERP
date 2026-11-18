/**
 * 13 nov 2026: el lote de paches del jue 12 nov no se usó (se hizo a mano porque faltaban
 * recetas); el dueño lo pasa a "paches hechos sin lote". Borra el lote, sus pedidos (pache_*_2026-11-12),
 * las notas DRAFT del lote y los avisos que los citan. La nota de Pacajá ya fue RECIBIDA (los paches
 * llegaron y entraron a su inventario): se deja tal cual. El lote no descontó insumos.
 * Respaldo JSON antes de borrar. Los pedidos del 14 no se tocan.
 */
const fs = require('fs');
const path = require('path');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const C = 'companies/tiO54slG1n9sk6k2ePCD';
const DAY = '2026-11-12';
const LOT = `pache_47824fd8d75f146b360080b66951ae99_${DAY}`;
const dumpCol = async (col) => (await col.get()).docs.map(d => ({ path: d.ref.path, data: d.data() }));
(async () => {
  const lotRef = db.doc(`${C}/productionLots/${LOT}`);
  const lot = await lotRef.get();
  if (!lot.exists) { console.log('El lote ya no existe'); return; }
  if (lot.data().stockDeducted || lot.data().status === 'COMPLETED') { console.error('El lote descontó o se cerró: no se borra'); process.exit(1); }
  const orders = (await db.collection(`${C}/productionOrders`).where('productionArea', '==', 'PACHERIA').get())
    .docs.filter(d => d.id.startsWith('pache_') && d.id.endsWith('_' + DAY));
  const allNotes = (await db.collection(`${C}/dispatchNotes`).where('originBranchId', '==', lot.data().producingBranchId).get())
    .docs.filter(n => JSON.stringify(n.data()).includes(LOT));
  const notes = allNotes.filter(n => n.data().status === 'DRAFT');
  const kept = allNotes.filter(n => n.data().status !== 'DRAFT');
  const ids = [LOT, ...orders.map(o => o.id), ...notes.map(n => n.id)];
  const notifs = (await db.collection(`${C}/notifications`).get()).docs.filter(d => ids.some(id => JSON.stringify(d.data()).includes(id)));
  const backup = {
    lot: { path: lotRef.path, data: lot.data(), lines: await dumpCol(lotRef.collection('lines')) },
    orders: [], notes: [], notifications: notifs.map(d => ({ path: d.ref.path, data: d.data() })),
    keptNotes: kept.map(n => n.id)
  };
  for (const o of orders) backup.orders.push({ path: o.ref.path, data: o.data(), lines: await dumpCol(o.ref.collection('lines')) });
  for (const n of notes) backup.notes.push({ path: n.ref.path, data: n.data(), lines: await dumpCol(n.ref.collection('lines')) });
  const file = path.join(__dirname, `backup_pacheria_lote_${DAY}_${new Date().toISOString().replace(/[:.]/g, '-')}.json`);
  fs.writeFileSync(file, JSON.stringify(backup, null, 2));
  console.log('Respaldo:', path.basename(file));
  console.log(`Pedidos ${orders.length}, notas DRAFT ${notes.length}, avisos ${notifs.length}; se dejan: ${kept.map(n => n.data().destinationBranchName + ' ' + n.data().status).join(', ')}`);
  const delWithLines = async (ref) => {
    for (const l of (await ref.collection('lines').get()).docs) await l.ref.delete();
    await ref.delete();
  };
  for (const n of notes) { await delWithLines(n.ref); console.log('  nota borrada', n.data().destinationBranchName); }
  await delWithLines(lotRef); console.log('  lote borrado', LOT);
  for (const o of orders) { await delWithLines(o.ref); console.log('  pedido borrado', o.id); }
  for (const d of notifs) { await d.ref.delete(); console.log('  aviso borrado', d.id); }
  console.log('Listo.');
})();
