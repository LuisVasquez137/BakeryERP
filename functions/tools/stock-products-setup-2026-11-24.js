/**
 * Productos para existencia de Calvario (24 nov 2026):
 *  - Pan tostado: se hace del Pan de molde (un molde trae 22 rodajas, la bolsa de tostado 14 →
 *    rendimiento 22/14). Queda "para existencia" en Calvario: lo encarga Calvario en su propio
 *    pedido en moldes, el panadero cuenta las bolsas que salieron y al cerrar el lote se descuentan
 *    los moldes de la tienda de Calvario (`plantTaskCountsOutput`). Las sucursales lo piden por
 *    solicitud, como el resto de lo de existencia.
 *  - Chiquiadores: la receta vieja "Ciiquiadores" (por peso, el doble de la nueva) se desactiva y
 *    deja de generar Chiquiadores; queda solo "Chiquiadores" por receta entera (salen 230).
 * Respaldo en backup_stock_products_*.json. Uso: node stock-products-setup-2026-11-24.js [--apply]
 */
const fs = require('fs');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const APPLY = process.argv.includes('--apply');
const c = db.collection('companies').doc('tiO54slG1n9sk6k2ePCD');

const TOSTADO = '6c3576eec3c8a29a4339542178e11890';
const MOLDE = 'c83ebeaa5398c57b8f7e8c68dc97e404';
const OLD_CHIQUI_RECIPE = 'f33a1b18279642c9d5cf93a32d8ad6d2';
const CHIQUI = '150188c555145fbb151b7e608f596a6e';

(async () => {
  const tRef = c.collection('products').doc(TOSTADO);
  const tostado = (await tRef.get()).data();
  const molde = (await c.collection('products').doc(MOLDE).get()).data();
  const rRef = c.collection('recipes').doc(OLD_CHIQUI_RECIPE);
  const oldRecipe = (await rRef.get()).data();
  const oldYields = (await rRef.collection('yields').get()).docs.filter((d) => d.data().productId === CHIQUI);

  const update = {
    transformFromProductId: MOLDE,
    transformFromProductName: molde.name,
    transformYield: 22 / 14,
    isMadeForStock: true,
    updatedAt: Date.now(),
  };
  console.log(`"${tostado.name}": se hace de "${molde.name}", rinde ${(22 / 14).toFixed(4)} por molde, para existencia (antes: ${tostado.isMadeForStock ? 'existencia' : 'pedido normal'}, de "${tostado.transformFromProductName || '-'}")`);
  console.log(`Receta "${oldRecipe.name}": activa ${oldRecipe.active} → false; se quita de "Productos que genera": ${oldYields.map((d) => d.data().productName).join(', ') || '(ya no estaba)'}`);
  if (!APPLY) { console.log('Vista previa. --apply para aplicar.'); return; }

  const file = `backup_stock_products_${new Date().toISOString().replace(/[:.]/g, '-')}.json`;
  fs.writeFileSync(file, JSON.stringify({ tostado, oldRecipe, oldYields: oldYields.map((d) => d.data()) }, null, 2));
  const b = db.batch();
  b.update(tRef, update);
  b.update(rRef, { active: false, yieldCount: 0, updatedAt: Date.now() });
  oldYields.forEach((d) => b.delete(d.ref));
  await b.commit();
  console.log(`Respaldo: ${file}\nAplicado.`);
})().catch((e) => { console.error(e); process.exit(1); });
