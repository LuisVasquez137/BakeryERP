// Solo lectura: anticipos abiertos (sin nombres ni teléfonos).
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const c = getFirestore().collection('companies').doc('tiO54slG1n9sk6k2ePCD');
(async () => {
  const ds = (await c.collection('customerDeposits').where('status', '==', 'OPEN').get()).docs.map((d) => d.data());
  console.log(ds.length, 'abiertos'); if (ds[0]) console.log(Object.keys(ds[0]).join(','));
  ds.sort((a, b) => (a.deliveryAt || 0) - (b.deliveryAt || 0)).forEach((d) => console.log(d.folio, d.branchName, '→', d.pickupBranchName, d.deliveryAt ? new Date(d.deliveryAt).toISOString().slice(0, 10) : '', 'Q' + d.amount, d.isRestaurant ? 'REST' : '', d.paidInFull ? 'PAGADO' : '', '|', d.description, '|', (d.itemNames || d.itemProductNames || []).join(','), d.orderId || ''));
})();
