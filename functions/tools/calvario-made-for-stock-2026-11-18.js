/**
 * Galletas de mantequilla, Chiquiadores y Espumillas se hacen de antemano en Calvario y se
 * trasladan (18 nov 2026): se marcan "Para existencia" (`isMadeForStock`). Desde ahí solo salen
 * en el pedido Calvario → Calvario; las demás sucursales las piden con "Pedir a otra sucursal".
 * Escritura parcial (solo el campo), con respaldo de los productos.
 *
 * Uso: node calvario-made-for-stock-2026-11-18.js           (vista previa)
 *      node calvario-made-for-stock-2026-11-18.js --apply
 */
const fs = require('fs');
const path = require('path');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const base = db.collection('companies').doc('tiO54slG1n9sk6k2ePCD');
const APPLY = process.argv.includes('--apply');
const IDS = {
  '779fdb82f6ad27b9bc79f7d81c008dda': 'Galletas de mantequilla',
  '150188c555145fbb151b7e608f596a6e': 'Chiquiadores',
  '7a47aec91c77f5a52bd79202ae273920': 'Espumillas',
};

(async () => {
  const branches = (await base.collection('branches').get()).docs.map((d) => ({ id: d.id, ...d.data() }));
  const backup = [];
  for (const [id, name] of Object.entries(IDS)) {
    const snap = await base.collection('products').doc(id).get();
    const p = snap.data();
    if (!p || p.name !== name) { console.error(`No cuadra el producto ${id} (${p && p.name})`); process.exit(1); }
    if (p.isPortion) { console.error(`${name} es porción: no puede ser para existencia`); process.exit(1); }
    const plants = branches.filter((b) => (b.assignedProductIds || []).includes(id) && (b.capabilities || []).includes('CAN_PRODUCE')).map((b) => b.name);
    if (plants.length !== 1 || plants[0] !== 'Calvario') { console.error(`${name}: plantas ${plants}`); process.exit(1); }
    console.log(`${name.padEnd(26)} isMadeForStock ${!!p.isMadeForStock} → true   planta: ${plants[0]}`);
    backup.push({ id, isMadeForStock: p.isMadeForStock ?? null });
  }
  if (!APPLY) { console.log('\nVista previa. Correr con --apply.'); return; }
  const file = path.join(__dirname, `backup_calvario_made_for_stock_${new Date().toISOString().replace(/[:.]/g, '-')}.json`);
  fs.writeFileSync(file, JSON.stringify(backup, null, 2));
  const batch = db.batch();
  Object.keys(IDS).forEach((id) => batch.update(base.collection('products').doc(id), { isMadeForStock: true, updatedAt: Date.now() }));
  await batch.commit();
  console.log(`Aplicado. Respaldo: ${file}`);
})().catch((e) => { console.error(e); process.exit(1); });
