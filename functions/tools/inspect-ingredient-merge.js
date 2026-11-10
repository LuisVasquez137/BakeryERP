/**
 * Solo lectura. Antes de juntar dos insumos en uno: qué tiene cada uno y quién los referencia.
 *
 * Busca los insumos por nombre (contiene el texto, sin importar mayúsculas). Las colecciones
 * grandes se consultan por campo (branchStocks, stockLots, plantIssues, compras por itemIds,
 * lotes por decoIngredientIds); las de catálogo, que son chicas, se recorren enteras buscando
 * cualquier texto igual a los ids, para no depender de una lista de campos que se quede corta.
 *
 * Uso: node inspect-ingredient-merge.js levadura
 */
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const COMPANY = 'tiO54slG1n9sk6k2ePCD';
const term = (process.argv[2] || 'levadura').toLowerCase();
const ms = (v) => v == null ? 0 : (typeof v === 'number' ? v : (v.toMillis ? v.toMillis() : 0));
const day = (t) => t ? new Date(t - 6 * 3600e3).toISOString().slice(0, 10) : '-';

function findRefs(obj, ids, path = '') {
  const hits = [];
  if (typeof obj === 'string') { if (ids.has(obj)) hits.push(path); return hits; }
  if (Array.isArray(obj)) { obj.forEach((v, i) => hits.push(...findRefs(v, ids, `${path}[${i}]`))); return hits; }
  if (obj && typeof obj === 'object' && !obj.toMillis) {
    for (const [k, v] of Object.entries(obj)) hits.push(...findRefs(v, ids, path ? `${path}.${k}` : k));
  }
  return hits;
}

(async () => {
  const c = db.collection('companies').doc(COMPANY);
  const ings = (await c.collection('ingredients').get()).docs
    .filter((d) => (d.get('name') || '').toLowerCase().includes(term));
  const ids = new Set(ings.map((d) => d.id));
  const idList = [...ids];
  const nameOf = (id) => ings.find((d) => d.id === id)?.get('name') || id;

  for (const d of ings) {
    console.log(`\n== ${d.get('name')} (${d.id}) active=${d.get('active')} usage=${d.get('usage') || '-'} units=${JSON.stringify(d.get('allowedUnits'))} cat=${d.get('category')} alerta=${d.get('stockAlert')} caduca=${d.get('isPerishable')}`);
    const fm = (await d.ref.collection('purchaseFormats').get()).docs;
    fm.forEach((f) => console.log(`   formato ${f.id}: "${f.get('description')}" · ${f.get('unitsPerPackage')} ${f.get('unit')} · Q${f.get('packageCost')} · prov=${f.get('supplierName')} default=${f.get('isDefault')} factura="${f.get('supplierItemName') || ''}"`));
    const mv = (await d.ref.collection('movements').get()).docs.map((m) => m.data())
      .sort((a, b) => ms(a.date) - ms(b.date));
    console.log(`   Kardex: ${mv.length} movimientos, ${day(ms(mv[0]?.date))} → ${day(ms(mv[mv.length - 1]?.date))}`);
    const byType = {};
    mv.forEach((m) => { byType[m.type] = (byType[m.type] || 0) + 1; });
    console.log('   por tipo:', JSON.stringify(byType));
    const subs = (await d.ref.listCollections()).map((s) => s.id);
    console.log('   subcolecciones:', subs.join(', '));
  }

  console.log('\n== branchStocks');
  for (const s of (await c.collection('branchStocks').where('ingredientId', 'in', idList).get()).docs) {
    console.log(`   ${s.id}: ${nameOf(s.get('ingredientId'))} · ${s.get('branchName') || s.get('branchId')} · ${s.get('currentStock')} ${s.get('unit') || ''}`);
  }
  // por si algún doc viejo no trae el campo ingredientId
  const allStocks = (await c.collection('branchStocks').get()).docs.filter((s) => idList.some((i) => s.id.endsWith('_' + i)) && !ids.has(s.get('ingredientId')));
  allStocks.forEach((s) => console.log(`   (sin campo) ${s.id}: ${JSON.stringify(s.data())}`));

  console.log('\n== stockLots');
  for (const s of (await c.collection('stockLots').where('ingredientId', 'in', idList).get()).docs) {
    console.log(`   ${s.id}: ${nameOf(s.get('ingredientId'))} · ${s.get('branchId')} · restante ${s.get('remainingQuantity')} vence ${day(ms(s.get('expiryDate')))}`);
  }

  console.log('\n== plantIssues');
  for (const s of (await c.collection('plantIssues').where('ingredientId', 'in', idList).get()).docs) {
    console.log(`   ${s.id}: ${nameOf(s.get('ingredientId'))} · ${day(ms(s.get('createdAt') || s.get('date')))} · ${s.get('status') || ''}`);
  }

  console.log('\n== compras (itemIds)');
  for (const p of (await c.collection('purchases').where('itemIds', 'array-contains-any', idList).get()).docs) {
    const lines = (await p.ref.collection('lines').get()).docs.filter((l) => findRefs(l.data(), ids).length);
    lines.forEach((l) => console.log(`   ${p.id} ${day(ms(p.get('date')))} ${p.get('supplierName') || ''}: ${nameOf(l.get('ingredientId'))} · ${l.get('packagesReceived')} × ${l.get('packageDescription')} · Q${l.get('packageCost')} · formato ${l.get('formatId')}`));
  }

  console.log('\n== productionLots (decoIngredientIds)');
  const lots = (await c.collection('productionLots').where('decoIngredientIds', 'array-contains-any', idList).get()).docs;
  console.log('  ', lots.length, 'lotes');

  console.log('\n== Catálogo recorrido completo');
  const CATALOG = ['products', 'recipes', 'preparations', 'preparationBatches', 'batchRecipes', 'packagingItems',
    'purchaseConcepts', 'suppliers', 'stockTransfers', 'transformations', 'productionAreas', 'settings'];
  async function walk(col, depth) {
    const snap = await col.get();
    let n = snap.size;
    for (const doc of snap.docs) {
      const h = findRefs(doc.data(), ids);
      if (h.length) console.log(`   ${doc.ref.path.replace(`companies/${COMPANY}/`, '')}  (${doc.get('name') || doc.get('productName') || ''}) -> ${h.join(', ')} = ${[...new Set(h.map((p) => nameOf(p.split('.').reduce((o, k) => o?.[k.replace(/\[\d+\]/, '')], doc.data()))))].join('/')}`);
      if (depth < 1) for (const sub of await doc.ref.listCollections()) n += await walk(sub, depth + 1);
    }
    return n;
  }
  for (const name of CATALOG) {
    const n = await walk(c.collection(name), 0);
    console.log(`   (${name}: ${n} docs)`);
  }
  console.log('\n== Colecciones de la empresa:', (await c.listCollections()).map((x) => x.id).join(', '));
})().catch((e) => { console.error(e); process.exit(1); });
