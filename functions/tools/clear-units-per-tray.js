/**
 * Quita "por bandeja" (unitsPerTray = 0) a productos que piden muy poco y nunca llenan bandeja.
 * Pedido del dueño 26 nov 2026: shecas. Respaldo antes. Sin --apply solo muestra.
 * Uso (desde functions/): node tools/clear-units-per-tray.js [--apply]
 */
const fs = require('fs');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const COMPANY = 'tiO54slG1n9sk6k2ePCD';
const APPLY = process.argv.includes('--apply');
const norm = (s) => (s || '').normalize('NFD').replace(/[̀-ͯ]/g, '').toLowerCase().trim();

(async () => {
  const docs = (await db.collection(`companies/${COMPANY}/products`).get()).docs;
  const shecas = docs.filter((d) => norm(d.get('name')).includes('sheca'));
  console.log('Todas las shecas:');
  shecas.forEach((d) => console.log(' ', d.get('name'), '| bandeja:', d.get('unitsPerTray') || 0, '| activo:', d.get('active') !== false, '|', d.id));
  const IDS = ['3af332e94b031c1b9e1f8fd8d72a85aa', '52ddd119aa4c21e2aff45d27055a28e2', '62dfa54d90ec1ecbe45a21d1fccb9c7f', 'bcd0449549e67546b0c91af8340ff18b', 'ee7323bb9dff8299d7d0eeaf72a7b620'];
  const targets = shecas.filter((d) => IDS.includes(d.id) && (d.get('unitsPerTray') || 0) > 0);
  targets.forEach((d) => console.log('→ quitar bandeja:', d.get('name')));
  console.log(`\nCon bandeja: ${targets.length}`);
  if (!APPLY) { console.log('Simulación. Para escribir: --apply'); return; }
  const at = new Date().toISOString();
  const file = `tools/backup_clear_units_per_tray_${at.replace(/[:.]/g, '-')}.json`;
  fs.writeFileSync(file, JSON.stringify(Object.fromEntries(targets.map((d) => [d.id, { name: d.get('name'), unitsPerTray: d.get('unitsPerTray') }])), null, 1));
  const batch = db.batch();
  targets.forEach((d) => batch.update(d.ref, { unitsPerTray: 0 }));
  await batch.commit();
  console.log(`Listo. Respaldo: ${file}`);
})();
