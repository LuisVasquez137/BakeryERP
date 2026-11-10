// Solo lectura: usuarios "Debora", lotes/pedidos de paches y sus notas de despacho.
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const C = 'companies/tiO54slG1n9sk6k2ePCD';
const t = (v) => v && v.toDate ? v.toDate().toISOString() : (typeof v === 'number' ? new Date(v).toISOString() : v);
(async () => {
  const users = await db.collection('users').get();
  for (const u of users.docs) {
    const x = u.data();
    if (JSON.stringify(x).toLowerCase().match(/d[eé]bora/)) {
      console.log('USER', u.id, x.name || x.displayName, x.email, 'role=', x.role, 'company=', x.companyId);
      console.log('  branch=', x.branchId, x.branchIds, 'perms=', JSON.stringify(x.permissions));
    }
  }
  const emps = await db.collection(`${C}/employees`).get();
  for (const e of emps.docs) {
    const x = e.data();
    if (JSON.stringify({ n: x.name, f: x.firstName, l: x.lastName }).toLowerCase().match(/d[eé]bora/))
      console.log('EMP', e.id, x.name || `${x.firstName} ${x.lastName}`, 'branch=', x.branchId, x.branchName, 'perms=', JSON.stringify(x.permissions), 'userId=', x.userId);
  }
  const lots = await db.collection(`${C}/productionLots`).where('productionArea', '==', 'PACHERIA').get();
  for (const d of lots.docs) {
    const x = d.data();
    const lines = await d.ref.collection('lines').get();
    console.log('LOT', d.id, x.status, 'created', t(x.createdAt), 'by', x.createdByUserName || x.startedByUserName, x.createdByUserId, 'started', t(x.startedAt));
    console.log('   keys', Object.keys(x).join(','));
    console.log('   lines', lines.size);
    const notes = (await db.collection(`${C}/dispatchNotes`).where('productionLotId', '==', d.id).get()).docs;
    notes.forEach(n => console.log('   note', n.id, n.data().status, n.data().destinationBranchName));
  }
  const orders = await db.collection(`${C}/productionOrders`).where('productionArea', '==', 'PACHERIA').get();
  for (const d of orders.docs) {
    const x = d.data();
    console.log('ORDER', d.id, x.status, x.sellingBranchName || x.branchName, 'lot=', x.productionLotId || x.lotId, 'upd', t(x.updatedAt));
  }
})();
