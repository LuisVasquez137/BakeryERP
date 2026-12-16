/**
 * Tamales navideños (16 dic 2026): 9 sabores nuevos, tradicionales Q11 → Q12, espinazo = "papa
 * cerdo grande" a Q22 con pita negra cruzada, y lista "Paches mayoreo" con los precios nuevos.
 * Todos los navideños (y el espinazo) rinden 11 por receta.
 *
 * Relleno: se copia el del sabor tradicional. NO lleva aceitunas, almendras ni la ciruela del
 * arroz: el dueño todavía no dio cuánto va en cada uno.
 *
 * Uso: node create-tamales-navidenos-2026-12-16.js            (vista previa)
 *      node create-tamales-navidenos-2026-12-16.js --apply    (respalda y escribe)
 */
const crypto = require('crypto');
const fs = require('fs');
const path = require('path');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore, FieldValue } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const APPLY = process.argv.includes('--apply');
const c = db.collection('companies').doc('tiO54slG1n9sk6k2ePCD');
const RETAIL = { id: 'piPwgHAmu5wkj8CSBgQR', name: 'Cliente final' };
const MAYOREO = 'LUYb7X1of6UTZTzKdlhM';
const BOMBERO = '47824fd8d75f146b360080b66951ae99';
const PER_BATCH = 11;
const R = { arroz: '7ec33a2ae5dd7f3c2ee22ce3211435ef', dulce: '29c8da243f5e34cb8f7c69e33d60bfc1', papa: 'd56bb1b6cff1a558ba6ef3ec867f31ba' };
const P = {
  dulcePollo: '09a7905aca16ccd5d276de42a6ededd0', papaCerdo: '2221a7b0ccfbd2dfd7bd235b335cb324',
  papaPollo: '32a85669901b10f8c7d588ad04720c24', arrozPollo: '5a9930e04f1bf9d0a3b8e5cd5c12a713',
  arrozCerdo: '81d013fec1fa469f31224e197c7b8ec5', dulcePlatano: 'f3ac17258b19b25c354f6b0679ade04d',
};
const ESPINAZO = 'cb6b50d8ed2582f2d22040378313c386';
const POLLO = { id: '8e52ac80823e3745ce1ec77afd5fd46f', name: 'Pollo filete de cadera' };
const CHULETA = 'c5d7dd6e0b5426c7b2131e86fea513b7';

const NEW = [
  ['Arroz navideño pollo especial', 16, 'NEGRO', 'arroz', P.arrozCerdo, true],
  ['Arroz navideño cerdo especial', 16, 'AZUL_NEGRO', 'arroz', P.arrozCerdo],
  ['Dulce navideño pollo especial', 16, 'VERDE_NEGRO', 'dulce', P.dulcePollo],
  ['Dulce navideño plátano especial', 16, 'NARANJA_NEGRO', 'dulce', P.dulcePlatano],
  ['Arroz navideño pollo grande', 22, 'ROJO_NEGRO_CRUZADO', 'arroz', P.arrozCerdo, true],
  ['Arroz navideño cerdo grande', 22, 'AZUL_CRUZADO', 'arroz', P.arrozCerdo],
  ['Dulce navideño pollo grande', 22, 'VERDE_CRUZADO', 'dulce', P.dulcePollo],
  ['Dulce navideño plátano grande', 22, 'NARANJA_CRUZADO', 'dulce', P.dulcePlatano],
  ['Papa pollo grande', 22, 'AMARILLO_CRUZADO', 'papa', P.papaPollo],
];

(async () => {
  const now = Date.now();
  const all = new Map((await c.collection('products').get()).docs.map((d) => [d.id, d.data()]));
  const dup = [...all.values()].filter((p) => NEW.some((n) => n[0].toLowerCase() === p.name.toLowerCase()));
  if (dup.length) { console.log('Ya existen:', dup.map((p) => p.name).join(', ')); process.exit(1); }
  for (const id of Object.values(P)) if (all.get(id).salePrice !== 11) throw new Error(`${all.get(id).name} ya no está a Q11`);

  const created = NEW.map(([name, price, pita, recipe, base, chicken]) => {
    const p = { ...all.get(base), id: crypto.randomBytes(16).toString('hex'), name, salePrice: price, pitaColor: pita,
      imageUrl: null, category: 'Otros', isMadeForStock: false, createdAt: now, updatedAt: now };
    // El arroz con pollo tradicional tiene 30 pasas por pache (los demás, 2): se parte del de cerdo.
    if (chicken) {
      const i = p.decorationIngredientIds.indexOf(CHULETA);
      p.decorationIngredientIds = p.decorationIngredientIds.map((x, k) => (k === i ? POLLO.id : x));
      p.decorationIngredientNames = p.decorationIngredientNames.map((x, k) => (k === i ? POLLO.name : x));
    }
    return { p, recipe };
  });
  created.forEach(({ p, recipe }) => console.log(`+ ${p.name} | Q${p.salePrice} | ${p.pitaColor} | ${recipe}, ${PER_BATCH}/receta | ${p.decorationIngredientNames.map((n, i) => `${n} ${p.decorationGramsPerUnit[i]}g`).join(', ')}`));
  Object.values(P).forEach((id) => console.log(`~ ${all.get(id).name}: Q11 → Q12`));
  console.log(`~ ${all.get(ESPINAZO).name}: Q16 → Q22, pita NEGRO → NEGRO_CRUZADO, 12 → ${PER_BATCH} por receta`);

  const listRef = c.collection('priceLists').doc(MAYOREO);
  const list = (await listRef.get()).data();
  console.log('~ Paches mayoreo: Q12→Q9, Q16→Q14, Q22→Q20 (antes', list.priceStepPublicPrices, list.priceStepListPrices, ')');
  const yieldsOf = {};
  for (const id of Object.values(R)) yieldsOf[id] = (await c.collection('recipes').doc(id).collection('yields').get()).docs.map((d) => d.data());
  const espYield = yieldsOf[R.papa].find((y) => y.productId === ESPINAZO);
  if (!APPLY) { console.log('\nVista previa: no se escribió nada.'); return; }

  const recipeDocs = {};
  for (const id of Object.values(R)) recipeDocs[id] = (await c.collection('recipes').doc(id).get()).data();
  const file = path.join(__dirname, `backup_tamales_navidenos_${new Date().toISOString().replace(/[:.]/g, '-')}.json`);
  fs.writeFileSync(file, JSON.stringify({
    products: [...Object.values(P), ESPINAZO].map((id) => all.get(id)), priceList: list, yields: yieldsOf, recipes: recipeDocs,
    createdProductIds: created.map((x) => x.p.id),
  }, null, 1));
  console.log('Respaldo:', file);

  const b = db.batch();
  const price = (id, v) => {
    const pid = `${id}_${RETAIL.id}`;
    b.set(c.collection('productPrices').doc(pid), { id: pid, productId: id, priceListId: RETAIL.id, priceListName: RETAIL.name, unitPrice: v, updatedAt: now });
  };
  for (const { p, recipe } of created) {
    b.set(c.collection('products').doc(p.id), p);
    price(p.id, p.salePrice);
    const yid = crypto.randomBytes(8).toString('hex');
    b.set(c.collection('recipes').doc(R[recipe]).collection('yields').doc(yid), { id: yid, productId: p.id, productName: p.name, unitsPerBatch: PER_BATCH });
  }
  for (const id of Object.values(P)) { b.update(c.collection('products').doc(id), { salePrice: 12, updatedAt: now }); price(id, 12); }
  b.update(c.collection('products').doc(ESPINAZO), { salePrice: 22, pitaColor: 'NEGRO_CRUZADO', updatedAt: now });
  price(ESPINAZO, 22);
  b.update(c.collection('recipes').doc(R.papa).collection('yields').doc(espYield.id), { unitsPerBatch: PER_BATCH });
  for (const [k, id] of Object.entries(R)) {
    b.update(c.collection('recipes').doc(id), { yieldCount: yieldsOf[id].length + created.filter((x) => x.recipe === k).length, updatedAt: now });
  }
  b.update(listRef, { priceStepPublicPrices: [12, 16, 22], priceStepListPrices: [9, 14, 20], notes: 'Tiendas que no son de la empresa: pache Q12 a Q9, Q16 a Q14, Q22 a Q20', updatedAt: now });
  b.update(c.collection('branches').doc(BOMBERO), { assignedProductIds: FieldValue.arrayUnion(...created.map((x) => x.p.id)) });
  await b.commit();
  console.log('Aplicado.');
})().catch((e) => { console.error(e); process.exit(1); });
