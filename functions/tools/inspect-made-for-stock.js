/**
 * Solo lectura: configuración de productos "para existencia" (pan molde, rosca...):
 * producto, sucursales que lo tienen asignado, receta que lo genera, stock por sucursal,
 * últimos pedidos/lotes que lo traen y traslados donde aparece.
 * Uso: node inspect-made-for-stock.js "molde" "rosca"
 */
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const COMPANY = 'tiO54slG1n9sk6k2ePCD';
const terms = (process.argv.slice(2).length ? process.argv.slice(2) : ['molde', 'rosca']).map((t) => t.toLowerCase());
const c = db.collection('companies').doc(COMPANY);
const ms = (v) => (v && v.toMillis ? v.toMillis() : typeof v === 'number' ? v : 0);
const day = (v) => (ms(v) ? new Date(ms(v)).toISOString().slice(0, 10) : '-');

(async () => {
  const org = (await db.collection('organizations').doc(COMPANY).get()).data() || {};
  console.log('EMPRESA', org.name, { usesMadeForStock: org.usesMadeForStock, usesBakedAhead: org.usesBakedAhead });

  const branches = (await c.collection('branches').get()).docs.map((d) => ({ id: d.id, ...d.data() }));
  const bName = (id) => (branches.find((b) => b.id === id) || {}).name || id;
  console.log('\nSUCURSALES');
  for (const b of branches) console.log(' ', b.id, b.name, 'capabilities:', JSON.stringify(b.capabilities || []), 'asignados:', (b.assignedProductIds || []).length);

  const products = (await c.collection('products').get()).docs
    .map((d) => ({ id: d.id, ...d.data() }))
    .filter((p) => terms.some((t) => (p.name || '').toLowerCase().includes(t)));
  const recipes = (await c.collection('recipes').get()).docs;
  const recipeYields = [];
  for (const r of recipes) {
    const y = (await r.ref.collection('yields').get()).docs.map((x) => x.data());
    recipeYields.push({ id: r.id, data: r.data(), yields: y });
  }
  const stocks = (await c.collection('finishedStocks').get()).docs.map((d) => d.data());
  const since = Date.now() - 30 * 86400000;
  const orders = (await c.collection('productionOrders').get()).docs.map((d) => ({ id: d.id, ...d.data() })).filter((o) => ms(o.createdAt) >= since || ms(o.date) >= since || ms(o.productionDate) >= since);
  const transfers = (await c.collection('stockTransfers').get()).docs.map((d) => ({ id: d.id, ...d.data() }));

  for (const p of products) {
    console.log('\n================ PRODUCTO', p.id, '|', p.name);
    console.log('  isMadeForStock:', p.isMadeForStock, '| plantStockMinimum:', p.plantStockMinimum, '| isPortion:', p.isPortion, '| active:', p.isActive ?? p.active,
      '| inHouse:', p.isInHouseProduced, '| rawWeightGrams:', p.rawWeightGrams, '| recipeId:', p.recipeId, '| area:', p.productionArea || '(panaderia)');
    const keepers = branches.filter((b) => (b.assignedProductIds || []).includes(p.id));
    console.log('  Asignado a:', keepers.map((b) => `${b.name}${(b.capabilities || []).includes('CAN_PRODUCE') ? ' [PRODUCE]' : ''}`).join(', ') || '(ninguna)');
    const recs = recipeYields.filter((r) => r.yields.some((y) => y.productId === p.id) || r.id === p.recipeId);
    for (const r of recs) {
      console.log('  RECETA', r.id, r.data.name, { minBatchFlourGrams: r.data.minBatchFlourGrams, inputMode: r.data.inputMode, batchProportional: r.data.batchProportional, yieldCount: r.data.yieldCount },
        'genera:', r.yields.map((y) => `${y.productName || y.productId}${y.quantity ? ' x' + y.quantity : ''}`).join(', '));
    }
    if (!recs.length) console.log('  RECETA: (ninguna)');
    for (const s of stocks.filter((s) => s.productId === p.id)) console.log('  STOCK', bName(s.branchId), s.quantity, 'costo prom', s.avgUnitCost);
    const ordHits = orders.filter((o) => JSON.stringify(o).includes(p.id));
    console.log('  Pedidos últimos 30 días que lo traen:', ordHits.length);
    for (const o of ordHits.slice(-8)) {
      const lines = (o.lines || []).filter((l) => l.productId === p.id);
      console.log('    ', day(o.date || o.productionDate || o.createdAt), bName(o.sellingBranchId || o.branchId), '→', bName(o.producingBranchId), o.status, lines.map((l) => l.quantity).join(','));
    }
    const trHits = transfers.filter((t) => JSON.stringify(t).includes(p.id));
    console.log('  Traslados que lo traen:', trHits.length);
    for (const t of trHits.slice(-8)) {
      const lines = (t.lines || []).filter((l) => l.productId === p.id);
      console.log('    ', day(t.createdAt), bName(t.fromBranchId), '→', bName(t.toBranchId), t.status, lines.map((l) => `pidió ${l.requestedQuantity ?? '-'} mandó ${l.quantity ?? l.sentQuantity ?? '-'}`).join(','));
    }
  }
})().catch((e) => { console.error(e); process.exit(1); });
