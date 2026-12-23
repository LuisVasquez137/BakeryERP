/**
 * Pedidos de paches de Jardines y La Esperanza para el jue 24 dic 2026 (los pasó el dueño el 22 dic).
 * El lote aún no existe: solo crea los pedidos PENDING; el lote y las notas los hace la app.
 * Aborta si el lote o alguno de los pedidos ya existe. Uso: node tools/add-paches-customers-2026-12-24.js [--apply]
 */
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const C = 'companies/tiO54slG1n9sk6k2ePCD', DAY = '2026-12-24', PLANT = '47824fd8d75f146b360080b66951ae99';
const APPLY = process.argv.includes('--apply');
const K = {
  AP: '5a9930e04f1bf9d0a3b8e5cd5c12a713', AC: '81d013fec1fa469f31224e197c7b8ec5', PP: '32a85669901b10f8c7d588ad04720c24',
  PC: '2221a7b0ccfbd2dfd7bd235b335cb324', DP: '09a7905aca16ccd5d276de42a6ededd0', DL: 'f3ac17258b19b25c354f6b0679ade04d',
  EAP: 'fbb8e857f8e8ecf1d49ae38d7b321b74', EAC: 'ee23eb22ce1a210cdc1f191192b7ca50', EDP: '4d51d6cbf2718f078134ffb68eb3109d',
  GAP: '1ffa697170457f9c189a9d8a39a3c92e', GAC: '2b749fcdb48db9e90a7f3b29cbd82cdf', GPP: '977b2699df5c7f8662a8561131c3b4db',
  GPC: 'cb6b50d8ed2582f2d22040378313c386', // "papa cerdo grande" = Pache De Espinazo (dueño, 16 dic)
  GDP: 'bc7b34659677b2ed6fd689492a1a57e6'
};
const REQUESTS = [
  ['ulIVxGcza4sEpkWxNUoR', 248, 'Incluye 30 para mostrador: 5 dulce/pollo, 15 arroz/cerdo, 10 papa/cerdo',
    { AP: 31, AC: 34 + 15, PP: 16, PC: 26 + 10, DP: 16 + 5, DL: 4, EAP: 26, EAC: 6, EDP: 39, GAP: 5, GAC: 6, GPP: 3, GPC: 4, GDP: 2 }],
  ['7JLNxER0JbqNZVQ27B7l', 76, 'Incluye 1 combo de Q80 (5 dulce/pollo + 1 arroz/cerdo; lleva 1 pan de molde aparte)',
    { AP: 14 + 5, AC: 1 + 3, PP: 11 + 5, DP: 5 + 11 + 5 + 8, EDP: 8 }]
];
db.runTransaction(async (t) => {
  if ((await t.get(db.doc(`${C}/productionLots/pache_${PLANT}_${DAY}`))).exists) throw new Error('El lote del 24 ya existe');
  const tplRef = db.doc(`${C}/productionOrders/pache_${PLANT}_${DAY}`), tpl = (await t.get(tplRef)).data();
  const tplLine = (await t.get(tplRef.collection('lines').limit(1))).docs[0].data();
  const list = (await t.get(db.doc(`${C}/priceLists/LUYb7X1of6UTZTzKdlhM`))).data();
  const prod = {}; for (const id of Object.values(K)) prod[id] = (await t.get(db.doc(`${C}/products/${id}`))).data();
  const now = Date.now(), w = [];
  for (const [cid, expected, notes, qty] of REQUESTS) {
    const cust = (await t.get(db.doc(`${C}/externalCustomers/${cid}`))).data();
    const ref = db.doc(`${C}/productionOrders/pache_c_${cid}_${DAY}`);
    if ((await t.get(ref)).exists) throw new Error(`Ya existe el pedido de ${cust.name}`);
    const items = Object.entries(qty), units = items.reduce((s, [, q]) => s + q, 0);
    if (units !== expected) throw new Error(`${cust.name}: ${units} != ${expected}`);
    console.log(`\n${cust.name}: ${units}`); let total = 0;
    const head = {
      id: ref.id, sellingBranchId: PLANT, sellingBranchName: tpl.producingBranchName, producingBranchId: PLANT,
      producingBranchName: tpl.producingBranchName, shiftId: '', shiftName: '', requestedDate: tpl.requestedDate,
      productionArea: 'PACHERIA', status: 'PENDING', isLateOrder: false, excludedFromLotPlanning: false, notes,
      createdByUserId: '', createdByUserName: 'Ingresado por fuera de la app', createdAt: now, updatedAt: now,
      lineCount: items.length, includedCustomerLineIds: [], customerId: cid, customerName: cust.name
    };
    w.push([ref, head]);
    for (const [k, q] of items) {
      const id = K[k], p = prod[id], i = list.priceStepPublicPrices.indexOf(p.salePrice), price = list.priceStepListPrices[i];
      total += q * (price || 0);
      console.log(`  ${q} ${p.name} ${p.productionArea} Q${p.salePrice} -> ${price === undefined ? 'SIN PRECIO MAYOREO' : 'Q' + price}`);
      const line = {
        id, productId: id, productName: p.name, requestedQuantity: q, productUnit: p.unit || tplLine.productUnit, rainBumpUnits: 0,
        trayRoundingUnits: 0, depositUnits: null, plantTask: '', earlyShiftQuantity: null, earlyShiftNote: '', isSpecial: false,
        specialRecipeId: '', specialRecipeName: '', specialRawWeightGrams: 0, specialPhotoUrl: '', specialUnitPrice: 0, customerLineRefs: []
      };
      w.push([ref.collection('lines').doc(id), line]);
      if (k === 'AP') console.log('  campos distintos a la plantilla:', [...Object.keys(tpl).filter(x => !(x in head)), ...Object.keys(tplLine).filter(x => !(x in line))].join(',') || 'ninguno');
    }
    console.log('  mayoreo Q' + total);
  }
  if (APPLY) w.forEach(([r, d]) => t.create(r, d));
}).then(async () => {
  if (!APPLY) return console.log('\nVista previa, no se escribió nada.');
  let all = 0;
  for (const o of (await db.collection(`${C}/productionOrders`).where('productionArea', '==', 'PACHERIA').get()).docs) {
    if (!o.id.endsWith(DAY)) continue;
    const u = (await o.ref.collection('lines').get()).docs.reduce((s, l) => s + l.data().requestedQuantity, 0); all += u;
    console.log('GUARDADO', o.data().customerName || o.data().sellingBranchName, o.data().status, u);
  }
  console.log('TOTAL', all);
}).catch(e => { console.error('ABORTADO:', e.message); process.exit(1); });
