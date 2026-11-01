/**
 * Revisa "Pan en platillos": qué platillos de ComandaYa hay, qué pan tienen asignado, y las
 * cuentas del restaurante recientes con el pan que descontaron (appliedBread). Solo lectura.
 *
 * Uso (desde functions/): node tools/inspect-dish-bread.js [--company=<id>] [--days=3]
 */
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');

initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const arg = (name) => {
  const a = process.argv.find((x) => x.startsWith(`--${name}=`));
  return a ? a.slice(name.length + 3) : null;
};
const COMPANY = arg('company') || 'tiO54slG1n9sk6k2ePCD';
const DAYS = Number(arg('days') || 3);
const ms = (v) => (v && v.toMillis ? v.toMillis() : Number(v) || 0);
const when = (v) => new Date(ms(v)).toLocaleString('es-GT', { timeZone: 'America/Guatemala' });

(async () => {
  const dishes = await db.collection(`companies/${COMPANY}/restaurantDishes`).get();
  console.log(`== Platillos (${dishes.size}) ==`);
  const dishById = {};
  for (const d of dishes.docs) {
    const x = d.data();
    dishById[d.id] = x;
    const bread = (x.breadProductIds || []).map((id, i) => `${x.breadQuantities?.[i]} × ${x.breadProductNames?.[i]}`).join(', ');
    console.log(`  ${x.dishName} [${d.id}] visto ${when(x.lastSeenAt)} → ${bread || '(sin pan)'}`);
  }

  const since = Date.now() - DAYS * 86400000;
  const sales = await db.collection(`companies/${COMPANY}/sales`).where('createdAt', '>=', since).get();
  const ext = sales.docs.filter((s) => s.data().externalId || s.data().externalOrderNumber);
  console.log(`\n== Cuentas del restaurante últimos ${DAYS} días (${ext.length}) ==`);
  for (const s of ext.sort((a, b) => ms(a.data().createdAt) - ms(b.data().createdAt))) {
    const x = s.data();
    const lines = await s.ref.collection('lines').get();
    const items = lines.docs.map((l) => `${l.data().quantity}×${l.data().productName}${dishById[l.data().productId]?.breadProductIds?.length ? '*' : ''}`).join(', ');
    const bread = Object.entries(x.appliedBread || {}).map(([, b]) => `${b.qty}×${b.name}`).join(', ');
    console.log(`  ${when(x.createdAt)} ${x.branchName} orden ${x.externalOrderNumber} ${x.status}: ${items}\n      pan descontado: ${bread || '—'}`);
  }

  const mv = await db.collection(`companies/${COMPANY}/finishedMovements`).where('type', '==', 'CONSUMO_RESTAURANTE').get();
  console.log(`\n== Kardex CONSUMO_RESTAURANTE (${mv.size}) ==`);
  for (const m of mv.docs) {
    const x = m.data();
    console.log(`  ${when(x.createdAt)} ${x.branchName} ${x.quantity} × ${x.productName} — ${x.notes || x.reference || ''}`);
  }
})();
