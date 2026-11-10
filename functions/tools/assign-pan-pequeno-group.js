/**
 * Platillo "Pan pequeño" (ComandaYa) → 1 de Pan Q0.50, cualquiera (pan de grupo, nov 2026).
 * Uso: node tools/assign-pan-pequeno-group.js [--apply]
 */
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const APPLY = process.argv.includes('--apply');
const c = db.collection('companies').doc('tiO54slG1n9sk6k2ePCD');
(async () => {
  const dishes = (await c.collection('restaurantDishes').get()).docs
    .filter((d) => /^pan peque/i.test((d.get('dishName') || '').trim()));
  dishes.forEach((d) => console.log('PLATILLO', d.id, JSON.stringify(d.get('dishName')), d.get('breadProductIds'), d.get('breadGroupIds')));
  const groups = (await c.collection('saleQuickGroups').get()).docs.filter((d) => d.get('sellAsGroup') === true);
  groups.forEach((g) => console.log('GRUPO', g.id, g.get('name'), g.get('groupLabel'), g.get('groupUnitPrice'), 'active=', g.get('active'), 'branches=', g.get('branchIds')));
  const q050 = groups.filter((g) => g.get('active') !== false && Math.abs((g.get('groupUnitPrice') || 0) - 0.5) < 1e-6);
  if (dishes.length !== 1 || q050.length !== 1) { console.log('No se puede decidir solo:', dishes.length, 'platillos,', q050.length, 'grupos Q0.50'); return; }
  const g = q050[0];
  const name = g.get('groupLabel') || g.get('name');
  const patch = { breadGroupIds: [g.id], breadGroupNames: [name], breadGroupQuantities: [1], reviewedAt: Date.now(), updatedAt: Date.now() };
  console.log('CAMBIO', dishes[0].id, patch);
  if (APPLY) { await dishes[0].ref.update(patch); console.log('Aplicado.'); }
})();
