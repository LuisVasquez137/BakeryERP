/**
 * Diagnóstico de solo lectura (nov 2026): catálogo completo de productos con lo que importa para
 * presentaciones (bolsa/cajita/suelto), categorías POS / grupos, y stock de tienda por sucursal.
 * Busca nombres repetidos (ej. "Francés" duplicado en Inventario de tienda). No escribe nada.
 *
 * Uso: node inspect-catalog-presentations.js [--company=<id>]
 */
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');

initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const companyArg = process.argv.find((a) => a.startsWith('--company='));
const COMPANY = companyArg ? companyArg.split('=')[1] : 'tiO54slG1n9sk6k2ePCD';
const base = db.collection('companies').doc(COMPANY);
const norm = (s) => String(s || '').normalize('NFD').replace(/[̀-ͯ]/g, '').toLowerCase().trim();

(async () => {
  const products = (await base.collection('products').get()).docs.map((d) => ({ id: d.id, ...d.data() }));
  console.log(`PRODUCTS ${products.length}`);
  const keys = new Set();
  products.forEach((p) => Object.keys(p).forEach((k) => keys.add(k)));
  console.log('FIELDS', [...keys].sort().join(','));
  products.sort((a, b) => norm(a.name).localeCompare(norm(b.name))).forEach((p) => {
    console.log(['P', p.id, p.name, `active=${p.active}`, `inHouse=${p.isInHouseProduced}`, `cat=${p.category || p.categoryName || ''}`,
      `price=${p.price ?? p.basePrice ?? p.retailPrice ?? ''}`, `unit=${p.unit || p.saleUnit || ''}`,
      `cost=${p.purchaseCost ?? p.standardCost ?? p.unitCost ?? ''}`, `linkIng=${p.linkedIngredientName || ''}x${p.ingredientUnitsPerSale ?? ''}`,
      `portionOf=${p.portionOfProductName || ''}`, `transformFrom=${p.transformFromProductName || ''}`,
      `madeForStock=${p.isMadeForStock || ''}`, `recipe=${p.recipeName || p.recipeId || ''}`].join(' | '));
  });
  const byName = {};
  products.forEach((p) => { (byName[norm(p.name)] = byName[norm(p.name)] || []).push(p); });
  console.log('\nDUP PRODUCT NAMES');
  Object.entries(byName).filter(([, l]) => l.length > 1).forEach(([n, l]) => console.log('  ', n, l.map((p) => `${p.id} active=${p.active}`).join(' ; ')));

  const cats = (await base.collection('posCategories').get()).docs.map((d) => ({ id: d.id, ...d.data() }));
  console.log(`\nPOS CATEGORIES ${cats.length}`);
  cats.forEach((c) => console.log('C', c.id, c.name, `group=${c.isPriceGroup ?? c.kind ?? c.type ?? ''}`, `price=${c.groupUnitPrice ?? c.unitPrice ?? ''}`,
    `products=${(c.productIds || []).length}`, `branches=${JSON.stringify(c.branchIds || [])}`, JSON.stringify(Object.keys(c))));

  const stocks = (await base.collection('finishedStocks').get()).docs.map((d) => ({ id: d.id, ...d.data() }));
  const prodIds = new Set(products.map((p) => p.id));
  console.log(`\nFINISHED STOCKS ${stocks.length}`);
  const sb = {};
  stocks.forEach((s) => { const k = `${s.branchId}|${norm(s.productName)}`; (sb[k] = sb[k] || []).push(s); });
  console.log('DUP STOCK NAMES PER BRANCH');
  Object.entries(sb).filter(([, l]) => l.length > 1).forEach(([k, l]) => console.log('  ', k, l.map((s) => `${s.id} pid=${s.productId} exists=${prodIds.has(s.productId)} stock=${s.currentStock}`).join(' ; ')));
  console.log('STOCKS WITH MISSING PRODUCT');
  stocks.filter((s) => !prodIds.has(s.productId)).forEach((s) => console.log('  ', s.id, s.branchName, s.productName, s.currentStock));
  const watch = ['hamburg', 'chiqui', 'galleta', 'espumill', 'piedra', 'frances', 'bolsa', 'cajita'];
  console.log('\nWATCH STOCKS');
  stocks.filter((s) => watch.some((w) => norm(s.productName).includes(w)))
    .sort((a, b) => norm(a.productName).localeCompare(norm(b.productName)))
    .forEach((s) => console.log('  ', s.branchName, '|', s.productName, `pid=${s.productId}`, `stock=${s.currentStock}`, `avg=${s.avgUnitCost}`));
})().catch((e) => { console.error(e); process.exit(1); });
