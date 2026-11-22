/**
 * Cheesecake de melocotón como receta por tanda (salen 9), en Calvario.
 *  1. "Melocoton Sabrolis" → "Melocoton": la marca pasa a la presentación de compra; se agrega la
 *     unidad "unidad" (= una mitad, ~63 g escurrida: lata de 470 g escurrido trae 6-9 mitades) y la
 *     lata se compra por su peso escurrido (470 g), que es lo que de verdad se usa.
 *  2. Insumo nuevo "Glaseado de melocotón" (marca Glit), se compra por manga.
 *  3. Receta "Cheese Cake Melocoton" pasa a por tanda: 9 por receta, con chiquiadores del
 *     inventario de la planta (2 por cheesecake).
 * Respaldo en backup_cheesecake_*.json. Uso: node setup-cheesecake-2026-11-21.js [--apply]
 */
const fs = require('fs');
const crypto = require('crypto');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const APPLY = process.argv.includes('--apply');
const c = db.collection('companies').doc('tiO54slG1n9sk6k2ePCD');

const MELOCOTON = '1180b7a4912bb165b484091aa1739026';
const RECIPE = 'f74804e18ed2d84e343185a254291403';
const QUESO_GRANEL = '793382bad391f0ef2cd5c89f60569c95';
const LECHE_COND = '57cf1b9905eada1feed7af558c984ec4';
const LIMON = '8749fc7e60165819dba35fa63dbc7386';
const GELATINA = '2b96ee16cb4b0c767baf0ef63b02cd06';
const CHIQUIADORES = '150188c555145fbb151b7e608f596a6e';
const MITAD_G = 63; // 470 g escurrido ÷ ~7.5 mitades

const hex = (n) => crypto.randomBytes(n).toString('hex');

(async () => {
  const now = Date.now();
  const melRef = c.collection('ingredients').doc(MELOCOTON);
  const mel = (await melRef.get()).data();
  const melFormats = (await melRef.collection('purchaseFormats').get()).docs.map((d) => ({ id: d.id, ...d.data() }));
  const melStocks = (await c.collection('branchStocks').where('ingredientId', '==', MELOCOTON).get()).docs;
  const melMoves = (await melRef.collection('movements').get()).docs.map((d) => d.data());
  const recRef = c.collection('recipes').doc(RECIPE);
  const rec = (await recRef.get()).data();
  const recComps = (await recRef.collection('components').get()).docs.map((d) => ({ id: d.id, ...d.data() }));
  const existingGlaze = (await c.collection('ingredients').get()).docs.filter((d) => /glas[eé]ado.*melocot/i.test(d.data().name));

  console.log('Melocotón hoy:', mel.name, mel.allowedUnits, 'uw', mel.unitWeightGrams);
  console.log('  formatos:', JSON.stringify(melFormats));
  console.log('  saldos:', melStocks.map((s) => `${s.data().branchName}=${s.data().currentStock}`).join(', '));
  console.log('  movimientos:', JSON.stringify(melMoves));
  console.log('Receta hoy:', rec.name, rec.inputMode, recComps.map((k) => `${k.ingredientName} ${k.inputQuantity} ${k.ingredientUnit}`));
  if (existingGlaze.length) { console.log('Ya existe un glaseado de melocotón:', existingGlaze.map((d) => d.data().name)); process.exit(1); }

  const backup = { mel, melFormats, melStocks: melStocks.map((s) => s.data()), rec, recComps };
  const file = `backup_cheesecake_${new Date().toISOString().replace(/[:.]/g, '-')}.json`;

  const glazeId = hex(16);
  const glaze = {
    id: glazeId, name: 'Glaseado de melocotón', category: 'Frutas y Rellenos', usage: 'PRODUCTION', barcode: '',
    allowedUnits: ['unidad'], unitWeightGrams: 0, stockAlert: null, isPerishable: false, tracksStock: true,
    notes: '1 unidad = 1 manga', active: true, createdAt: now, updatedAt: now, formatsVersion: now,
  };
  const glazeFormatId = hex(8);
  const glazeFormat = {
    id: glazeFormatId, description: 'manga', unit: 'unidad', supplierId: null, supplierName: null,
    unitsPerPackage: 1, packageCost: 0, isDefault: true, supplierItemName: 'glaseado de melocotón en manga', brand: 'Glit', barcode: '',
  };

  const comp = (order, f) => ({
    id: hex(8), stageId: '', ingredientId: '', ingredientName: '', ingredientUnit: '', percentage: 0, inputQuantity: 0,
    productId: '', productName: '', section: '', deductsFromStock: true, eggPart: '', isBase: false, order, ...f,
  });
  const components = [
    comp(0, { ingredientId: QUESO_GRANEL, ingredientName: 'Queso Crema Granel', ingredientUnit: 'oz', inputQuantity: 8 }),
    comp(1, { ingredientId: LECHE_COND, ingredientName: 'Leche Condensada', ingredientUnit: 'gr', inputQuantity: 592.5 }),
    comp(2, { ingredientId: LIMON, ingredientName: 'Limon', ingredientUnit: 'unidad', inputQuantity: 2 }),
    comp(3, { ingredientId: GELATINA, ingredientName: 'Gelatina Sin Sabor', ingredientUnit: 'gr', inputQuantity: 20 }),
    comp(4, { ingredientId: MELOCOTON, ingredientName: 'Melocoton', ingredientUnit: 'unidad', inputQuantity: 1.5 }),
    comp(5, { ingredientId: glazeId, ingredientName: 'Glaseado de melocotón', ingredientUnit: 'unidad', inputQuantity: 1 }),
    comp(6, { productId: CHIQUIADORES, productName: 'Chiquiadores', ingredientName: 'Chiquiadores', ingredientUnit: 'unidad', inputQuantity: 18 }),
  ];
  console.log('\nVa a quedar: receta por tanda, salen 9');
  components.forEach((k) => console.log(`  ${k.inputQuantity} ${k.ingredientUnit} ${k.ingredientName}${k.productId ? ' (producto, del inventario de la planta)' : ''}`));

  if (!APPLY) { console.log('\nVista previa. Correr con --apply para aplicar.'); return; }
  fs.writeFileSync(file, JSON.stringify(backup, null, 2));
  console.log(`Respaldo: ${file}`);

  const batch = db.batch();
  const units = [...mel.allowedUnits];
  if (!units.includes('unidad')) units.push('unidad'); // la primera (unidad base del saldo) no cambia
  batch.update(melRef, { name: 'Melocoton', allowedUnits: units, unitWeightGrams: MITAD_G, notes: '1 unidad = 1 mitad de lata (~63 g escurrida)', updatedAt: now, formatsVersion: now });
  melFormats.forEach((f) => batch.update(melRef.collection('purchaseFormats').doc(f.id), {
    brand: 'Sabrolis', unitsPerPackage: 470, description: 'lata (470 g escurrido)', barcode: f.barcode || '',
  }));
  melStocks.forEach((s) => batch.update(s.ref, { ingredientName: 'Melocoton' }));

  const gRef = c.collection('ingredients').doc(glazeId);
  batch.set(gRef, glaze);
  batch.set(gRef.collection('purchaseFormats').doc(glazeFormatId), glazeFormat);

  recComps.forEach((k) => batch.delete(recRef.collection('components').doc(k.id)));
  components.forEach((k) => batch.set(recRef.collection('components').doc(k.id), k));
  batch.update(recRef, {
    inputMode: 'BATCH', batchYield: 9, batchUnitName: 'Receta', batchProportional: false, orderByBatch: false,
    minBatchFlourGrams: 0, updatedAt: now,
  });
  await batch.commit();
  console.log('Aplicado.');
})().catch((e) => { console.error(e); process.exit(1); });
