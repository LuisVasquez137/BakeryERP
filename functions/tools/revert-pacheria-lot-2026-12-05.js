/**
 * 4 dic 2026: en Bombero se dio "Armar lote" (y se inició) a la pachería del sábado 5 dic por
 * equivocación; faltan pedidos por ingresar. Revierte al estado "sin lote": borra el lote y sus
 * líneas, las notas de despacho DRAFT que nacieron al iniciarlo y los avisos "empezó a producir".
 * Los pedidos (pache_*_2026-12-05) NO se tocan: siguen PENDING y editables.
 * Aborta si el lote descontó stock o si alguna nota ya avanzó de DRAFT. Respaldo JSON antes.
 * Uso: node tools/revert-pacheria-lot-2026-12-05.js          (vista previa)
 *      node tools/revert-pacheria-lot-2026-12-05.js --apply  (borra)
 */
const fs = require('fs');
const path = require('path');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const C = 'companies/tiO54slG1n9sk6k2ePCD';
const DAY = '2026-12-05';
const LOT = `pache_47824fd8d75f146b360080b66951ae99_${DAY}`;
const APPLY = process.argv.includes('--apply');
const dumpCol = async (col) => (await col.get()).docs.map(d => ({ path: d.ref.path, data: d.data() }));
(async () => {
  const lotRef = db.doc(`${C}/productionLots/${LOT}`);
  const lot = await lotRef.get();
  if (!lot.exists) { console.log('El lote ya no existe'); return; }
  const L = lot.data();
  if (L.stockDeducted || L.status === 'COMPLETED') { console.error('El lote descontó o se cerró: no se borra'); process.exit(1); }
  const orderIds = L.sourceOrderIds || [];
  const notes = (await db.collection(`${C}/dispatchNotes`).where('originBranchId', '==', L.producingBranchId).get())
    .docs.filter(n => n.data().productionLotId === LOT || JSON.stringify(n.data()).includes(LOT));
  const advanced = notes.filter(n => n.data().status !== 'DRAFT');
  if (advanced.length) {
    console.error('Notas que ya avanzaron, no se borra nada:', advanced.map(n => `${n.id} ${n.data().status}`));
    process.exit(1);
  }
  const notifs = [];
  for (const id of [LOT, ...orderIds, ...notes.map(n => n.id)]) {
    const q = await db.collection(`${C}/notifications`).where('targetId', '==', id).get();
    q.docs.filter(d => (d.data().createdAt || 0) >= (L.createdAt || 0) - 60000 && !notifs.some(x => x.id === d.id)).forEach(d => notifs.push(d));
  }
  console.log(`Lote ${LOT} (${L.status}), notas DRAFT ${notes.length}, avisos ${notifs.length}`);
  notes.forEach(n => console.log('  nota', n.id, n.data().destinationBranchName));
  notifs.forEach(d => console.log('  aviso', d.id, d.data().type, d.data().title));
  for (const o of orderIds) {
    const od = await db.doc(`${C}/productionOrders/${o}`).get();
    console.log('  pedido (se queda)', o, od.exists ? od.data().status : 'NO EXISTE');
  }
  if (!APPLY) { console.log('\nVista previa. Correr con --apply para borrar.'); return; }
  const backup = {
    lot: { path: lotRef.path, data: L, lines: await dumpCol(lotRef.collection('lines')) },
    notes: [], notifications: notifs.map(d => ({ path: d.ref.path, data: d.data() }))
  };
  for (const n of notes) backup.notes.push({ path: n.ref.path, data: n.data(), lines: await dumpCol(n.ref.collection('lines')) });
  const file = path.join(__dirname, `backup_pacheria_lote_${DAY}_${new Date().toISOString().replace(/[:.]/g, '-')}.json`);
  fs.writeFileSync(file, JSON.stringify(backup, null, 2));
  console.log('Respaldo:', path.basename(file));
  const delWithLines = async (ref) => {
    for (const l of (await ref.collection('lines').get()).docs) await l.ref.delete();
    await ref.delete();
  };
  for (const n of notes) { await delWithLines(n.ref); console.log('  nota borrada', n.data().destinationBranchName); }
  await delWithLines(lotRef); console.log('  lote borrado', LOT);
  for (const d of notifs) { await d.ref.delete(); console.log('  aviso borrado', d.id); }
  console.log('Listo.');
})();
