/**
 * Pan Molde se prepara de quintal en quintal (15 dic 2026): activa `kneadInParts` en la receta.
 * Uso: node pan-molde-knead-in-parts-2026-12-15.js [--apply]
 */
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const ref = getFirestore().doc('companies/tiO54slG1n9sk6k2ePCD/recipes/3cff2d42c25d800c3e79ba2a2f90ecb4');
(async () => {
  const show = async (label) => {
    const r = (await ref.get()).data();
    console.log(label, r.name, r.inputMode, r.batchYield, r.batchUnitName, 'kneadInParts =', r.kneadInParts);
    return r;
  };
  const r = await show('Antes:  ');
  if (r.name !== 'Pan Molde' || r.inputMode !== 'BATCH') throw new Error('No es la receta esperada');
  if (!process.argv.includes('--apply')) return console.log('Vista previa. Correr con --apply.');
  await ref.update({ kneadInParts: true, updatedAt: Date.now() });
  await show('Después:');
})().catch((e) => { console.error(e); process.exit(1); });
