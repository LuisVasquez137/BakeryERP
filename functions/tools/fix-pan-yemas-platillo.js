/**
 * "Pan de Yemas Pequeño" (platillo de ComandaYa) estaba asignado al pan de yemas GRANDE.
 * Lo cambia al producto pan de yemas pequeño. Uso: node tools/fix-pan-yemas-platillo.js [--apply]
 */
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const APPLY = process.argv.includes('--apply');
const c = db.collection('companies').doc('tiO54slG1n9sk6k2ePCD');
(async () => {
  const dishes = (await c.collection('restaurantDishes').get()).docs.filter((d) => /yema/i.test(d.get('dishName') || ''));
  dishes.forEach((d) => console.log('PLATILLO', d.id, d.get('dishName'), d.get('breadProductIds'), d.get('breadProductNames'), d.get('breadQuantities')));
  const prods = (await c.collection('products').get()).docs.filter((d) => /yema/i.test(d.get('name') || ''));
  prods.forEach((d) => console.log('PRODUCTO', d.id, d.get('name'), 'active=', d.get('active'), 'linked=', d.get('linkedIngredientId') || ''));
  const dish = dishes.find((d) => /peque/i.test(d.get('dishName')));
  const small = prods.filter((d) => /peque/i.test(d.get('name')) && d.get('active') !== false);
  if (!dish || small.length !== 1) { console.log('No se puede decidir solo: platillo', !!dish, 'pequeños', small.length); return; }
  const qty = (dish.get('breadQuantities') || [1]).reduce((a, b) => a + b, 0) || 1;
  const patch = { breadProductIds: [small[0].id], breadProductNames: [small[0].get('name')], breadQuantities: [qty], reviewedAt: Date.now(), updatedAt: Date.now() };
  console.log('CAMBIO', dish.id, '→', patch);
  if (APPLY) { await dish.ref.update(patch); console.log('Aplicado.'); }
})();
