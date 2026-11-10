// Lista lotes y notas de despacho de paches (ids pache_*) para revisar su turno.
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const C = 'companies/tiO54slG1n9sk6k2ePCD';
(async () => {
  const lots = await db.collection(`${C}/productionLots`).where('productionArea', '==', 'PACHERIA').get();
  for (const d of lots.docs) {
    const x = d.data();
    console.log('lot', d.id, x.status, 'shift=', JSON.stringify(x.shiftId));
    const notes = await db.collection(`${C}/dispatchNotes`).where('productionLotId', '==', d.id).get();
    notes.docs.forEach(n => console.log('  note', n.id, n.data().status, 'shift=', JSON.stringify(n.data().shiftId)));
  }
  console.log('total lots', lots.size);
})();
