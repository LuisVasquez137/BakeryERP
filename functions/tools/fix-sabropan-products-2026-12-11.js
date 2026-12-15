// Auditoría de productos Sabropan (11 dic 2026). Decisiones del dueño:
//  1. Unir productos de reventa repetidos (el que se queda tiene proveedor/código).
//  2. Sprite/Coca de 355: "botella desechable" vs lata; leche entera y queso crema repetidos.
//  3. Insumos de cocina/planta dados de alta como producto de reventa → al insumo; el producto
//     se desactiva y su saldo se pone en cero con AJUSTE (no MERMA) para que salga del conteo.
//  4. Categorías vacías y nombres.
// Corregir = escribir la diferencia: el Kardex viejo no se toca.
// Uso: node tools/fix-sabropan-products-2026-12-11.js           (simulación)
//      node tools/fix-sabropan-products-2026-12-11.js --apply
const { initializeApp } = require('firebase-admin/app');
const { getFirestore, FieldValue } = require('firebase-admin/firestore');
const fs = require('fs');
const crypto = require('crypto');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const c = db.collection('companies').doc('tiO54slG1n9sk6k2ePCD');
const APPLY = process.argv.includes('--apply');
const REF = 'fix_productos_2026_12_11';
const now = Date.now();
const newId = () => crypto.randomBytes(16).toString('hex');

// [duplicado, se queda]
const MERGES = [
  ['0cbbc6dc3f140224ff8084679ca5ef2b', '9cb83e6165f4f5789573934190d85cae'], // jamón 400gr. → Jamon Chimex 20 400 Gr
  ['d0923b69f3e0c908a33102f0ead19fa4', '81521270dba38dfb27b544a37aeff8a3'], // impack americano → Queso americano la villita 8 rodajas
  ['943a777ae4c24acb19a8a3716085547a', 'b6799e6e4c8545bca18aa5f67413f748'], // americano amarillo → La Villita 16 rodajas
  ['49d6f095b91029bb05fab035a7e949f7', '73e6076094bcb1002164352765b0c764'], // Salchichas Fud 266 → salchicha pavo 266g
  ['2c5a71a0fe866ff40f049635b30b47da', '4bae1e1c91d1e6d3945ac58e9607c154'], // Salchichas Fud 500 → salchicha pavo CAM
  ['156930df4e6798e1253fe3bde29fb7fa', '0c714a457ebede10b5bdf6625f2feba5'], // Leche entera 900ml foremost → Leche Entera Foremost Caja
  ['5ce42dcce416e94a30201407bd61ab7f', '01170dde8b5bf7a2f8e090a345bfce54'], // Queso Crema Foremost Caja → Queso Crema 110g Brick
];

const RENAMES = {
  '38f34ea50564190600a2331c3cfac8b5': 'Sprite botella desechable 355 ml',
  'e8cb6b07eb35bb767198c5bc8efaba86': 'Coca Cola botella desechable 355 ml',
};
const SHECA_COLORADA = 'Sheca colorada Pequeña';

const SUPPLY_CAT = 'Comestibles (cocina y cafetería)';
// Producto de reventa → insumo. `to` = id de insumo existente; si no, `create` lo da de alta.
// `format` es la presentación que se agrega (o `formatPatch` para completar una existente).
const TO_INGREDIENT = [
  { product: 'f491609201b7a2878af8553f7b1cee30', to: '9c134432028e2d9283043993a0d999eb', // chimex → Salchicha
    formatPatch: { id: '1feb02263ddbe806', supplierId: '3ba4a998d8414d405228355d8cab7c53', supplierName: 'Chimex' } },
  { product: 'c5113c0214d662581e63c99cebb8df7f', to: 'f7db35ed06aef2729360569a5e23ba10', // polvo para hornear → Royal
    format: { description: 'saco 50 lb', unit: 'lb', unitsPerPackage: 50, packageCost: 195, supplierItemName: 'polvo para hornear' } },
  { product: '66d064a90ace8a733d1b4aa561619b89', to: '0711ad80c5472e51daf41a853dbafd67' }, // viuda → Viuda (ya tiene la presentación)
  { product: '5ed548323dd6b68d953b08a4abdc349c', create: { name: 'Leche UHT Dos Pinos (bolsa)', usage: 'SUPPLY', category: SUPPLY_CAT, units: ['unidad'] },
    format: { description: 'caja de 14 bolsas', unit: 'unidad', unitsPerPackage: 14, packageCost: 142.8, supplierItemName: 'leche uht Pin' } },
  { product: '098b5a2bd0580b38bfab4f8f1839610d', create: { name: 'Retazo de pechuga de pollo', usage: 'SUPPLY', category: SUPPLY_CAT, units: ['lb'] },
    format: { description: 'libra', unit: 'lb', unitsPerPackage: 1, packageCost: 15.5245, supplierItemName: 'retazo de pechuga de pollo' } },
  { product: 'a9f1e67d072568d98957846fc2e57702', create: { name: 'Torta de carne 4 oz', usage: 'SUPPLY', category: SUPPLY_CAT, units: ['unidad'] },
    format: { description: 'caja de 20 tortas', unit: 'unidad', unitsPerPackage: 20, packageCost: 155, supplierItemName: 'torta de carne 4onz' } },
  { product: 'e504f9c618caf1255b3228048f3077b3', create: { name: 'Chuleta', usage: 'SUPPLY', category: SUPPLY_CAT, units: ['lb'] },
    format: { description: 'libra', unit: 'lb', unitsPerPackage: 1, packageCost: 20.98, supplierItemName: 'chuleta' } },
  { product: '1a8fa7bad1c29f23662fa82df7151cc7', create: { name: 'Chorizo', usage: 'SUPPLY', category: SUPPLY_CAT, units: ['unidad'] },
    format: { description: 'unidad', unit: 'unidad', unitsPerPackage: 1, packageCost: 6, supplierItemName: 'chorizo' } },
  { product: '1debfd78dc978104a77a3ac87f2e8231', create: { name: 'Longaniza', usage: 'SUPPLY', category: SUPPLY_CAT, units: ['unidad'] },
    format: { description: 'unidad', unit: 'unidad', unitsPerPackage: 1, packageCost: 6, supplierItemName: 'longanizas' } },
  { product: '6991b7b9ba468e330d34454c304f76c4', create: { name: 'Pollo pierna y cuadril', usage: 'SUPPLY', category: SUPPLY_CAT, units: ['lb'] },
    format: { description: 'bolsa 10 lb', unit: 'lb', unitsPerPackage: 10, packageCost: 67.5, supplierItemName: 'pollo pierna y cuadril blanco' } },
  { product: 'c62f4f6fe2fa8e2a17b5c4f5c7e68472', create: { name: 'Gaseosa Fanta y Sprite (restaurante)', usage: 'SUPPLY', category: SUPPLY_CAT, units: ['unidad'] },
    format: { description: 'caja de 24 botellas', unit: 'unidad', unitsPerPackage: 24, packageCost: 81.5, supplierItemName: 'fanta naranja y Sprite' } },
  { product: 'd772853fc9fb3a70b84252e4262fd364', create: { name: 'Mantequilla sin sal (maqueta)', usage: 'PRODUCTION', category: 'Grasas', units: ['unidad'] },
    format: { description: 'maqueta', unit: 'unidad', unitsPerPackage: 1, packageCost: 190, supplierItemName: 'Mantequilla sin sal' } },
  // "coca cola" Q74.98: la encargada anotó que es la de vidrio repetida. Solo se desactiva.
  { product: '9d4a93b083645f67a130f7ce0155a058' },
];

const CATEGORY_FIX = {
  Panadería: ['Concha grande (pan suave)', 'Sheca colorada Pequeña.', 'Sheca negra grande', 'Sheca con platano y frijol'],
  Pastelería: ['Pie De Blue Berry Porcion', 'Pastel tres leches chocolate porcion pequeña'],
  Repostería: ['Rosquitas de panela (bolsa x16)'],
};

const FMT_FIELDS = ['Ids', 'Descriptions', 'Units', 'UnitsPerPackage', 'PackageCosts', 'SupplierIds',
  'SupplierNames', 'SupplierItemNames', 'Barcodes', 'Defaults', 'Brands'];

(async () => {
  const products = Object.fromEntries((await c.collection('products').get()).docs.map(d => [d.id, d.data()]));
  const stocks = (await c.collection('finishedStocks').get()).docs.map(d => d.data());
  const groups = (await c.collection('saleQuickGroups').get()).docs;
  const branches = (await c.collection('branches').get()).docs;
  const promos = (await c.collection('promotions').get()).docs.map(d => d.data());
  const backup = { at: new Date(now).toISOString(), products: {}, stocks: {}, groups: {}, branches: {}, ingredients: {} };
  const writes = []; // [ref, data] escrituras parciales (merge)
  const moves = [];  // movimientos de stock terminado
  const off = new Set(); // productos que se desactivan

  const keep = id => { backup.products[id] = products[id]; return products[id]; };
  const stockOf = id => stocks.filter(s => s.productId === id && Math.abs(s.currentStock || 0) > 1e-9);

  // 1-2. Uniones
  for (const [dropId, keepId] of MERGES) {
    const drop = keep(dropId), kp = keep(keepId);
    if (!drop || !kp) { console.log('NO EXISTE', dropId, keepId); continue; }
    if (drop.active === false) { console.log(`Ya unido: ${drop.name}`); continue; }
    const patch = { updatedAt: now };
    if (!(kp.purchaseFormatIds || []).length && (drop.purchaseFormatIds || []).length) {
      FMT_FIELDS.forEach(f => { if (drop['purchaseFormat' + f] != null) patch['purchaseFormat' + f] = drop['purchaseFormat' + f]; });
      ['supplierId', 'supplierName', 'purchaseCost'].forEach(f => { if (drop[f] != null) patch[f] = drop[f]; });
    }
    if (!kp.barcode && drop.barcode) patch.barcode = drop.barcode;
    if (!kp.imageUrl && drop.imageUrl) patch.imageUrl = drop.imageUrl;
    console.log(`UNIR "${drop.name}" → "${kp.name}"  hereda: ${Object.keys(patch).filter(k => k !== 'updatedAt').join(', ') || '(nada)'}`);
    writes.push([c.collection('products').doc(keepId), patch]);
    writes.push([c.collection('products').doc(dropId), { active: false, name: drop.name + ' (unido)', barcode: '', updatedAt: now }]);
    off.add(dropId);
    stockOf(dropId).forEach(s => {
      backup.stocks[s.id] = s;
      console.log(`   pasar ${s.currentStock} en ${s.branchName}`);
      moves.push({ id: `${REF}_out_${s.branchId}_${dropId}`, productId: dropId, productName: drop.name, qty: -s.currentStock, s,
        reason: `Unido a "${kp.name}" (producto repetido)` });
      moves.push({ id: `${REF}_in_${s.branchId}_${dropId}`, productId: keepId, productName: kp.name, qty: s.currentStock, s,
        reason: `Unido desde "${drop.name}" repetido` });
    });
  }

  // 2. Nombres
  for (const [id, name] of Object.entries(RENAMES)) {
    const p = keep(id);
    if (p.name === name) continue;
    console.log(`RENOMBRAR "${p.name}" → "${name}"`);
    writes.push([c.collection('products').doc(id), { name, updatedAt: now }]);
  }

  // 3. Productos que son insumos
  const ingCol = c.collection('ingredients');
  for (const t of TO_INGREDIENT) {
    const p = keep(t.product);
    if (!p) { console.log('NO EXISTE', t.product); continue; }
    if (p.active === false) { console.log(`Ya movido: ${p.name}`); continue; }
    let ingId = t.to, ingName;
    if (t.to) {
      const ing = (await ingCol.doc(t.to).get()).data();
      backup.ingredients[t.to] = ing;
      ingName = ing.name;
    } else if (t.create) {
      const existing = (await ingCol.where('name', '==', t.create.name).get()).docs[0];
      ingId = existing ? existing.id : newId();
      ingName = t.create.name;
      if (!existing) writes.push([ingCol.doc(ingId), {
        id: ingId, name: t.create.name, usage: t.create.usage, category: t.create.category,
        tracksStock: false, isPerishable: false, notes: null, unitWeightGrams: 0, stockAlert: null,
        active: true, barcode: '', allowedUnits: t.create.units, createdAt: now, updatedAt: now, formatsVersion: now,
      }]);
    }
    if (ingId && t.format) {
      const fid = `${REF}_${t.product.slice(0, 8)}`;
      writes.push([ingCol.doc(ingId).collection('purchaseFormats').doc(fid), {
        id: fid, ...t.format, supplierId: p.supplierId || '', supplierName: p.supplierName || '',
        isDefault: !t.to, brand: '', barcode: '',
      }]);
      writes.push([ingCol.doc(ingId), { formatsVersion: now, updatedAt: now }]);
    }
    if (ingId && t.formatPatch) {
      const { id, ...rest } = t.formatPatch;
      writes.push([ingCol.doc(ingId).collection('purchaseFormats').doc(id), rest]);
      writes.push([ingCol.doc(ingId), { formatsVersion: now, updatedAt: now }]);
    }
    const label = ingName ? `insumo "${ingName}"${t.create ? ' (nuevo)' : ''}` : 'solo desactivar';
    console.log(`A INSUMO "${p.name}" → ${label}`);
    writes.push([c.collection('products').doc(t.product), {
      active: false, name: `${p.name} (pasado a insumo)`, barcode: '', updatedAt: now,
    }]);
    off.add(t.product);
    stockOf(t.product).forEach(s => {
      backup.stocks[s.id] = s;
      console.log(`   saldo ${s.currentStock} en ${s.branchName} → 0 (AJUSTE)`);
      moves.push({ id: `${REF}_zero_${s.branchId}_${t.product}`, productId: t.product, productName: p.name, qty: -s.currentStock, s,
        reason: ingName ? `No es producto de venta: pasado al insumo "${ingName}"` : 'Producto repetido (coca de vidrio): se desactiva' });
    });
  }

  // 4. Categorías y nombres
  for (const [cat, names] of Object.entries(CATEGORY_FIX)) for (const n of names) {
    const p = Object.values(products).find(x => x.name === n);
    if (!p) { console.log('NO EXISTE', n); continue; }
    keep(p.id);
    const patch = { category: cat, updatedAt: now };
    if (n === 'Sheca colorada Pequeña.') patch.name = SHECA_COLORADA;
    console.log(`CATEGORÍA "${n}" ${p.category || '(vacía)'} → ${cat}${patch.name ? ` · nombre "${patch.name}"` : ''}`);
    writes.push([c.collection('products').doc(p.id), patch]);
  }

  // Lo desactivado sale de grupos del POS y asignaciones de sucursal.
  const offIds = [...off];
  groups.forEach(g => {
    const ids = (g.get('productIds') || []).filter(id => off.has(id));
    if (!ids.length) return;
    backup.groups[g.id] = g.data();
    console.log(`GRUPO POS "${g.get('name')}": quitar ${ids.map(id => products[id].name).join(', ')}`);
    writes.push([g.ref, { productIds: FieldValue.arrayRemove(...ids) }]);
  });
  branches.forEach(b => {
    const ids = (b.get('assignedProductIds') || []).filter(id => off.has(id));
    if (!ids.length) return;
    backup.branches[b.id] = { assignedProductIds: b.get('assignedProductIds') };
    console.log(`SUCURSAL ${b.get('name')}: quitar asignación de ${ids.length}`);
    writes.push([b.ref, { assignedProductIds: FieldValue.arrayRemove(...ids) }]);
  });
  promos.filter(x => off.has(x.productId) && x.active !== false)
    .forEach(x => console.log(`OJO oferta activa ${x.id} en producto desactivado ${products[x.productId].name}`));

  const file = `tools/backup_productos_sabropan_${backup.at.replace(/[:.]/g, '-')}.json`;
  fs.writeFileSync(file, JSON.stringify(backup, null, 1));
  console.log(`\nRespaldo: ${file} · ${writes.length} escrituras + ${moves.length} movimientos · ${offIds.length} productos desactivados`);
  if (!APPLY) { console.log('Simulación. Para escribir: --apply'); return; }

  for (let i = 0; i < writes.length; i += 400) {
    const b = db.batch();
    writes.slice(i, i + 400).forEach(([ref, data]) => b.set(ref, data, { merge: true }));
    await b.commit();
  }
  for (const mv of moves) await applyOnce(mv);
  console.log('Listo.');
})();

/** Igual que FirebaseFinishedStockRepository.applyMovementOnce: id fijo, stock y Kardex juntos. */
async function applyOnce(mv) {
  const moveRef = c.collection('finishedMovements').doc(mv.id);
  const stockRef = c.collection('finishedStocks').doc(`${mv.s.branchId}_${mv.productId}`);
  const cost = mv.s.avgUnitCost || 0;
  await db.runTransaction(async (tx) => {
    if ((await tx.get(moveRef)).exists) return;
    const s = await tx.get(stockRef);
    const cur = s.exists ? (s.get('currentStock') || 0) : 0;
    const avg = s.exists ? (s.get('avgUnitCost') || 0) : 0;
    const next = cur + mv.qty;
    const newAvg = mv.qty > 0 ? (next > 0 ? (cur * avg + mv.qty * cost) / next : cost) : avg;
    const t = Date.now();
    tx.set(stockRef, {
      id: stockRef.id, branchId: mv.s.branchId, branchName: mv.s.branchName, productId: mv.productId,
      productName: mv.productName, currentStock: next, avgUnitCost: newAvg, updatedAt: t,
    }, { merge: true });
    tx.set(moveRef, {
      id: mv.id, productId: mv.productId, productName: mv.productName, branchId: mv.s.branchId,
      branchName: mv.s.branchName, type: 'AJUSTE', quantity: mv.qty, unitPriceAtMovement: cost,
      referenceType: 'ADJUSTMENT', referenceId: REF, reason: mv.reason,
      createdByUserId: 'system', createdByUserName: 'Auditoría de productos 11 dic', createdAt: t,
    });
  });
}
