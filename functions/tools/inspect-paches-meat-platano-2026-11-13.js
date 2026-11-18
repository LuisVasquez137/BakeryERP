/** 13 nov 2026: revisa unidad de carnes, plátano y adornos de paches con plátano/naranja. Solo lectura. */
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const C = 'companies/tiO54slG1n9sk6k2ePCD';
const norm = s => (s || '').toLowerCase().normalize('NFD').replace(/[̀-ͯ]/g, '');
(async () => {
  const ings = await db.collection(`${C}/ingredients`).get();
  for (const d of ings.docs) {
    const x = d.data(); const n = norm(x.name);
    if (/chuleta|cadera|platano|pitan|naranja/.test(n)) {
      console.log('ING', d.id, JSON.stringify({ name: x.name, unit: x.unit, usage: x.usage, tracksStock: x.tracksStock, unitWeightGrams: x.unitWeightGrams, countingWeightGrams: x.countingWeightGrams, costPerUnit: x.costPerUnit, avgCost: x.averageCost }));
      const f = await db.collection(`${C}/ingredients/${d.id}/purchaseFormats`).get();
      f.docs.forEach(p => { const y = p.data(); console.log('   FMT', JSON.stringify({ name: y.name, unit: y.unit, qty: y.quantity ?? y.contentQuantity, contentUnit: y.contentUnit, price: y.price ?? y.lastPrice })); });
    }
  }
  const prods = await db.collection(`${C}/products`).get();
  for (const d of prods.docs) {
    const x = d.data(); const n = norm(x.name);
    if (/pache/.test(n) && /platano|pitan|naranja|dulce/.test(n)) {
      console.log('PROD', d.id, x.name, 'active=', x.active);
      (x.decorationIngredientNames || []).forEach((nm, i) => console.log('   DEC', i, nm || x.decorationPreparationNames?.[i], 'ing=', x.decorationIngredientIds?.[i], 'g=', x.decorationGramsPerUnit?.[i], 'pcs=', x.decorationPiecesPerUnit?.[i], 'upp=', x.decorationUnitsPerProduct?.[i]));
    }
  }
})();
