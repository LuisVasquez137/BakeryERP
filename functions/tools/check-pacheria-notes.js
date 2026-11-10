const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const C = 'companies/tiO54slG1n9sk6k2ePCD';
(async () => {
  const lotId = process.argv[2];
  const lot = (await db.doc(`${C}/productionLots/${lotId}`).get()).data();
  console.log('lot keys', Object.keys(lot).join(','));
  console.log('status', lot.status, 'date', lot.productionDate, 'sourceOrderIds', lot.sourceOrderIds);
  const all = await db.collection(`${C}/dispatchNotes`).where('originBranchId', '==', lot.producingBranchId).get();
  const mine = all.docs.filter(d => JSON.stringify(d.data()).includes(lotId));
  mine.forEach(n => { const x = n.data(); console.log('note', n.id, x.status, 'shift=', JSON.stringify(x.shiftId), 'dest', x.destinationBranchName, 'date', x.productionDate); });
  console.log('notes found', mine.length);
})();
