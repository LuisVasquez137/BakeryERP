// Solo lectura: insumos con saldo en Bombero (para el descuento de la pachería del miércoles 11 nov).
// Uso: cd functions && node tools/inspect-pacheria-ingredients-2026-11-13.js
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const C = 'companies/tiO54slG1n9sk6k2ePCD';
(async () => {
  const branches = (await db.collection(`${C}/branches`).get()).docs.map(d => ({ id: d.id, name: d.data().name }));
  console.log('SUCURSALES', JSON.stringify(branches));
  const ings = (await db.collection(`${C}/ingredients`).get()).docs;
  const stocks = (await db.collection(`${C}/branchStocks`).get()).docs.map(d => d.data());
  for (const d of ings) {
    const x = d.data();
    const st = stocks.filter(s => s.ingredientId === d.id && s.currentStock !== undefined).map(s => `${s.branchName}:${s.currentStock}`).join(' | ');
    console.log([d.id, x.name, x.unit || '', JSON.stringify(x.allowedUnits || []), x.unitWeightGrams ?? '', x.usage || '', x.tracksStock, st].join(' ; '));
  }
})();
