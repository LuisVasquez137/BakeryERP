// Asigna "Pan Tostado Molde Integral" a Bombero (planta que lo tuesta). Escritura parcial
// (arrayUnion, no pisa el resto de la sucursal) con respaldo de la lista antes.
const fs = require('fs');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore, FieldValue } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const C = 'companies/tiO54slG1n9sk6k2ePCD';
const BOM = '47824fd8d75f146b360080b66951ae99';
const PROD = '077ec043e6fe5f03738ce8c63b103eb7';
(async () => {
  const ref = db.doc(`${C}/branches/${BOM}`);
  const ids = (await ref.get()).data().assignedProductIds || [];
  if (ids.includes(PROD)) { console.log('ya estaba asignado'); return; }
  const file = `backup_bombero_assigned_${new Date().toISOString().replace(/[:.]/g, '-')}.json`;
  fs.writeFileSync(file, JSON.stringify({ branchId: BOM, assignedProductIds: ids }, null, 2));
  await ref.update({ assignedProductIds: FieldValue.arrayUnion(PROD) });
  const after = (await ref.get()).data().assignedProductIds || [];
  console.log('asignado:', after.includes(PROD), '| antes', ids.length, 'después', after.length, '| respaldo', file);
})();
