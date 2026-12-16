/**
 * Combos navideños 2026 en `saleCombos` (los aplica la caja sola; ver pos-ventas.md, "Combos").
 * No hay pantalla para editarlos: se cambian aquí y se vuelve a correr (ids fijos, no duplica).
 * Uso: node create-combos-navidenos-2026-12-16.js [--apply]
 */
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const c = db.collection('companies').doc('tiO54slG1n9sk6k2ePCD');
const MOLDE = 'c83ebeaa5398c57b8f7e8c68dc97e404';
(async () => {
  const paches = (await c.collection('products').get()).docs.map((d) => d.data()).filter((p) => p.active && p.productionArea === 'PACHERIA');
  const at = (price) => paches.filter((p) => p.salePrice === price).map((p) => p.id);
  const combos = [
    ['navidad2026_1', 'Combo Familiar 1', 80, 6, at(12)],
    ['navidad2026_2', 'Combo Familiar 2', 100, 6, at(16)],
    ['navidad2026_3', 'Combo Familiar 3', 135, 6, at(22)],
    // Pide "pan de molde grande": en el catálogo solo existe "Pan de molde".
    ['navidad2026_mega', 'Combo Mega Cena Navideña', 190, 12, at(16)],
  ];
  const b = db.batch();
  for (const [id, name, price, itemCount, itemProductIds] of combos) {
    console.log(`${name}: Q${price}, ${itemCount} de [${itemProductIds.map((i) => paches.find((p) => p.id === i).name).join(', ')}] + 1 Pan de molde`);
    b.set(c.collection('saleCombos').doc(id), { id, name, price, itemCount, itemProductIds, companionProductIds: [MOLDE],
      startDate: '2026-12-16', endDate: '2026-12-31', active: true, updatedAt: Date.now() });
  }
  if (process.argv.includes('--apply')) { await b.commit(); console.log('Aplicado.'); } else console.log('Vista previa.');
})().catch((e) => { console.error(e); process.exit(1); });
