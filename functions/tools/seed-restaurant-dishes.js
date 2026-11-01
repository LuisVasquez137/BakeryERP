/**
 * Da de alta en "Pan en platillos" (`restaurantDishes`) todos los platillos que han llegado
 * alguna vez de ComandaYa. El servidor solo los crea al llegar una cuenta nueva, así que los
 * que se vendieron antes del 28 oct (Concha mantequilla, Pan Grande Tradicional…) no
 * aparecían para asignarles pan.
 *
 * Solo crea los que faltan, con nombre y última vez visto; nunca toca el pan ya asignado.
 * No mueve inventario.
 *
 * Uso (desde functions/):
 *   node tools/seed-restaurant-dishes.js [--company=<id>] [--apply]
 * En seco por defecto: muestra qué crearía.
 */
const { initializeApp } = require('firebase-admin/app');
const { getFirestore, FieldPath } = require('firebase-admin/firestore');

initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const arg = (name) => {
  const a = process.argv.find((x) => x.startsWith(`--${name}=`));
  return a ? a.slice(name.length + 3) : null;
};
const COMPANY = arg('company') || 'tiO54slG1n9sk6k2ePCD';
const APPLY = process.argv.includes('--apply');

(async () => {
  // Las cuentas de ComandaYa tienen id `comandaya_…`.
  const sales = await db.collection(`companies/${COMPANY}/sales`)
    .where(FieldPath.documentId(), '>=', 'comandaya_')
    .where(FieldPath.documentId(), '<', 'comandaya`')
    .get();
  const seen = {};
  for (const s of sales.docs) {
    const at = Number(s.data().createdAt) || 0;
    const lines = await s.ref.collection('lines').get();
    for (const l of lines.docs) {
      const { productId, productName } = l.data();
      if (!productId) continue;
      const prev = seen[productId];
      if (!prev || at > prev.lastSeenAt) seen[productId] = { dishName: productName || '', lastSeenAt: at };
    }
  }

  const existing = await db.collection(`companies/${COMPANY}/restaurantDishes`).get();
  const known = new Set(existing.docs.map((d) => d.id));
  const missing = Object.entries(seen).filter(([id]) => !known.has(id));
  console.log(`${sales.size} cuentas, ${Object.keys(seen).length} platillos distintos, ${known.size} ya dados de alta, faltan ${missing.length}:`);
  missing.sort((a, b) => a[1].dishName.localeCompare(b[1].dishName))
    .forEach(([id, d]) => console.log(`  +  ${d.dishName} [${id}]`));

  if (!APPLY) { console.log('\nEn seco. Agrega --apply para crearlos.'); return; }
  for (let i = 0; i < missing.length; i += 400) {
    const batch = db.batch();
    for (const [id, d] of missing.slice(i, i + 400)) {
      batch.set(db.doc(`companies/${COMPANY}/restaurantDishes/${id}`),
        { externalItemId: id, dishName: d.dishName, lastSeenAt: d.lastSeenAt }, { merge: true });
    }
    await batch.commit();
  }
  console.log(`\nCreados ${missing.length}.`);
})();
