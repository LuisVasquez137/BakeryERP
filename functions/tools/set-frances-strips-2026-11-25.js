/**
 * Tiras del francés (unitsPerStrip, 25 nov 2026): Francés, integral y ajo/queso = 6; grande = 5.
 * Uso: node tools/set-frances-strips-2026-11-25.js [--apply --id=PRODUCTO:N ...]
 */
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const APPLY = process.argv.includes('--apply');
const c = db.collection('companies').doc('tiO54slG1n9sk6k2ePCD');
(async () => {
  const docs = (await c.collection('products').get()).docs
    .filter((d) => /franc[eé]s/i.test(d.get('name') || ''));
  docs.forEach((d) => console.log(d.id, JSON.stringify(d.get('name')), 'active=', d.get('active'),
    'tray=', d.get('unitsPerTray'), 'strip=', d.get('unitsPerStrip'), 'inHouse=', d.get('isInHouseProduced')));
  const ids = process.argv.filter((a) => a.startsWith('--id=')).map((a) => a.slice(5).split(':'));
  if (!APPLY) return;
  // --id=PRODUCTO:N (N por defecto 6)
  for (const [id, n] of ids) {
    const strip = Number(n || 6);
    await c.collection('products').doc(id).update({ unitsPerStrip: strip });
    console.log('Aplicado', id, strip);
  }
})();
