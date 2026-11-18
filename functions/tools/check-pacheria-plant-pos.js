// Solo lectura: ¿la planta de los paches es la misma sucursal donde abre caja? (motivo "Para paches")
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const C = 'companies/tiO54slG1n9sk6k2ePCD';
(async () => {
  const prods = await db.collection(`${C}/products`).where('productionArea', '==', 'PACHERIA').get();
  const ids = new Set(prods.docs.filter(d => d.data().active !== false).map(d => d.id));
  const branches = await db.collection(`${C}/branches`).get();
  for (const b of branches.docs) {
    const x = b.data();
    const caps = x.capabilities || [];
    const paches = (x.assignedProductIds || []).filter(id => ids.has(id)).length;
    const sessions = await db.collection(`${C}/cashSessions`).where('branchId', '==', b.id).limit(1).get();
    if (caps.includes('CAN_PRODUCE') || paches > 0)
      console.log(b.id, x.name, 'caps=', caps.join(','), 'pachesAsignados=', paches, 'tieneCaja=', !sessions.empty);
  }
})();
