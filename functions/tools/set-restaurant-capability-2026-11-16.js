/**
 * Marca HAS_RESTAURANT en las sucursales con cocina (16 nov 2026): Bombero, Democracia y Salida
 * De Almolonga, las que tienen ventas del canal restaurante. Uso: node tools/set-restaurant-capability-2026-11-16.js [--apply]
 */
const fs = require('fs');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore, FieldValue } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const APPLY = process.argv.includes('--apply');
const c = db.collection('companies').doc('tiO54slG1n9sk6k2ePCD');
const IDS = ['47824fd8d75f146b360080b66951ae99', '7c72132c7c97052f49228125523aa886', 'd8d272024e5b75373ba09a7acced5d51'];
(async () => {
  const backup = [];
  for (const id of IDS) {
    const d = await c.collection('branches').doc(id).get();
    backup.push({ id, name: d.get('name'), capabilities: d.get('capabilities') });
    console.log(d.get('name'), JSON.stringify(d.get('capabilities')), '→ + HAS_RESTAURANT');
  }
  if (!APPLY) return console.log('Vista previa. Agrega --apply.');
  fs.writeFileSync(`tools/backup_restaurant_capability_${new Date().toISOString().replace(/[:.]/g, '-')}.json`, JSON.stringify(backup, null, 2));
  for (const id of IDS) await c.collection('branches').doc(id).update({ capabilities: FieldValue.arrayUnion('HAS_RESTAURANT'), updatedAt: Date.now() });
  console.log('Aplicado.');
})();
