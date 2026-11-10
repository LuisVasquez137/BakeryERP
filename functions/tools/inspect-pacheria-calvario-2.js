const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const C = 'companies/tiO54slG1n9sk6k2ePCD';
(async () => {
  const u = await db.doc('users/YxsccF0AiCbZoYQvlcuSUwi2PBP2').get();
  const x = u.data() || {};
  console.log('USER', u.id, x.displayName, x.email, x.role, 'branches=', JSON.stringify(x.branchIds), 'perms=', JSON.stringify(x.permissions));
  for (const id of ['pache_47824fd8d75f146b360080b66951ae99_2026-11-12', 'pache_47824fd8d75f146b360080b66951ae99_2026-11-14']) {
    const l = (await db.doc(`${C}/productionLots/${id}`).get()).data();
    console.log(id, 'stockDeducted=', l.stockDeducted, 'started=', l.startedAt, 'emp=', l.startedByEmployeeId, 'sources=', JSON.stringify(l.sourceOrderIds), 'updated', new Date(l.updatedAt).toISOString());
    const notes = (await db.collection(`${C}/dispatchNotes`).where('originBranchId', '==', l.producingBranchId).get()).docs.filter(n => JSON.stringify(n.data()).includes(id));
    console.log('  notes citing', notes.length);
    const notifs = (await db.collection(`${C}/notifications`).get()).docs.filter(d => JSON.stringify(d.data()).includes(id));
    console.log('  notifs citing', notifs.length);
  }
  const ings = await db.collection(`${C}/ingredients`).get();
  let n = 0;
  for (const ing of ings.docs) for (const m of (await ing.ref.collection('movements').where('reference', '>=', 'pache_').where('reference', '<', 'pache`').get()).docs) { n++; console.log('MOVE', ing.data().name, m.data().reference, m.data().quantity); }
  console.log('moves', n);
})();
