/**
 * 18 dic 2026: los pedidos de paches de Jardines y La Esperanza para el sáb 19 no se ingresaron y
 * el lote ya estaba en producción. Crea los dos pedidos, los suma al lote (como addOrderToLot) y
 * crea sus notas de despacho DRAFT (como createDispatchNotesForLot). Todo en UNA transacción;
 * aborta si los pedidos ya existen o el lote ya no está IN_PROGRESS. Respaldo JSON antes.
 * Uso: node tools/add-late-paches-customers-2026-12-19.js --esp='{"PP":7,...}' --jar='{...}' [--apply]
 */
const fs = require('fs');
const path = require('path');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore, FieldValue } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const C = 'companies/tiO54slG1n9sk6k2ePCD';
const DAY = '2026-12-19';
const PLANT = '47824fd8d75f146b360080b66951ae99';
const LOT = `pache_${PLANT}_${DAY}`;
const APPLY = process.argv.includes('--apply');
const KEYS = {
  PP: '32a85669901b10f8c7d588ad04720c24', PC: '2221a7b0ccfbd2dfd7bd235b335cb324',
  AP: '5a9930e04f1bf9d0a3b8e5cd5c12a713', AC: '81d013fec1fa469f31224e197c7b8ec5',
  DP: '09a7905aca16ccd5d276de42a6ededd0', DL: 'f3ac17258b19b25c354f6b0679ade04d',
  ANC: 'ee23eb22ce1a210cdc1f191192b7ca50'
};
const arg = (n) => JSON.parse(process.argv.find(a => a.startsWith(`--${n}=`)).slice(n.length + 3));
const REQUESTS = [['7JLNxER0JbqNZVQ27B7l', arg('esp')], ['ulIVxGcza4sEpkWxNUoR', arg('jar')]];
(async () => {
  const lotRef = db.doc(`${C}/productionLots/${LOT}`);
  const plan = await db.runTransaction(async (t) => {
    const lot = (await t.get(lotRef)).data();
    if (!lot || lot.status !== 'IN_PROGRESS' || lot.stockDeducted) throw new Error(`El lote está ${lot && lot.status}`);
    const lineDocs = (await t.get(lotRef.collection('lines'))).docs;
    const notes = (await t.get(db.collection(`${C}/dispatchNotes`).where('lotId', '==', LOT))).docs;
    const listRef = db.doc(`${C}/priceLists/LUYb7X1of6UTZTzKdlhM`);
    const list = (await t.get(listRef)).data();
    const overrides = (await t.get(db.collection(`${C}/productPrices`).where('priceListId', '==', listRef.id))).size;
    if (overrides) throw new Error('La lista tiene precios fijos por producto; revisar');
    const products = {};
    for (const id of Object.values(KEYS)) products[id] = (await t.get(db.doc(`${C}/products/${id}`))).data();
    const now = Date.now(), add = {}, out = { lot, lines: lineDocs.map(d => d.data()), writes: [] };
    console.log('Notas que ya tiene el lote:', notes.map(n => `${n.data().destinationBranchName} ${n.data().status}`).join(', '));
    for (const [customerId, qty] of REQUESTS) {
      const customer = (await t.get(db.doc(`${C}/externalCustomers/${customerId}`))).data();
      const orderId = `pache_c_${customerId}_${DAY}`, orderRef = db.doc(`${C}/productionOrders/${orderId}`);
      if ((await t.get(orderRef)).exists || lot.sourceOrderIds.includes(orderId) || notes.some(n => n.data().sourceOrderId === orderId)) throw new Error(`Ya existe ${orderId}`);
      if (customer.priceListId !== listRef.id) throw new Error('Lista del cliente distinta');
      const items = Object.entries(qty).map(([k, q]) => {
        const id = KEYS[k]; if (!id || !(q > 0)) throw new Error(`Renglón malo ${k}`);
        const p = products[id], i = list.priceStepPublicPrices.indexOf(p.salePrice);
        if (i < 0) throw new Error(`Sin precio de mayoreo: ${p.name} Q${p.salePrice}`);
        const ll = lineDocs.find(d => d.data().productId === id);
        if (!ll) throw new Error(`Sin línea en el lote: ${p.name}`);
        if (ll.data().producedCountConfirmed) throw new Error(`Ya contaron ${p.name}`);
        add[ll.id] = (add[ll.id] || 0) + q;
        return { id, q, name: ll.data().productName, unit: ll.data().productUnit, price: list.priceStepListPrices[i] };
      });
      const units = items.reduce((s, i) => s + i.q, 0);
      console.log(`\n${customer.name}: ${units} paches, Q${items.reduce((s, i) => s + i.q * i.price, 0)}`);
      items.forEach(i => console.log(`   ${i.q} x ${i.name} a Q${i.price}`));
      out.writes.push([orderRef, {
        id: orderId, sellingBranchId: PLANT, sellingBranchName: lot.producingBranchName, producingBranchId: PLANT,
        producingBranchName: lot.producingBranchName, shiftId: '', shiftName: '', requestedDate: lot.productionDate,
        productionArea: 'PACHERIA', status: 'PENDING', isLateOrder: false, excludedFromLotPlanning: false, notes: null,
        createdByUserId: '', createdByUserName: 'Ingresado por fuera de la app', createdAt: now, updatedAt: now,
        lineCount: items.length, includedCustomerLineIds: [], customerId, customerName: customer.name
      }]);
      const noteRef = db.collection(`${C}/dispatchNotes`).doc();
      out.writes.push([noteRef, {
        id: noteRef.id, lotId: LOT, sourceOrderId: orderId, originBranchId: PLANT, originBranchName: lot.producingBranchName,
        destinationType: 'CUSTOMER', destinationBranchId: null, destinationBranchName: customer.name,
        destinationCustomerId: customerId, destinationCustomerName: customer.name, productionDate: lot.productionDate,
        shiftId: lot.shiftId, shiftName: lot.shiftName, status: 'DRAFT', priceListId: listRef.id, priceListName: list.name,
        hasPriceMissing: false, hasDiscrepancy: false, createdAt: now, updatedAt: now, lineCount: items.length, plannedUnits: units, packedUnits: 0
      }, customerId]);
      for (const i of items) {
        out.writes.push([orderRef.collection('lines').doc(i.id), {
          id: i.id, productId: i.id, productName: i.name, requestedQuantity: i.q, productUnit: i.unit, rainBumpUnits: 0,
          trayRoundingUnits: 0, depositUnits: null, plantTask: '', earlyShiftQuantity: null, earlyShiftNote: '', isSpecial: false,
          specialRecipeId: '', specialRecipeName: '', specialRawWeightGrams: 0, specialPhotoUrl: '', specialUnitPrice: 0, customerLineRefs: []
        }]);
        const r = noteRef.collection('lines').doc();
        out.writes.push([r, {
          id: r.id, productId: i.id, productName: i.name, productUnit: i.unit, requestedQuantity: i.q, packedQuantity: i.q,
          unitWholesalePrice: i.price, priceSource: 'LIST_FACTOR', isSpecial: false, specialRawWeightGrams: 0, specialRecipeId: '', specialRecipeName: ''
        }]);
      }
    }
    // Plantilla: una nota de cliente real, para igualar campos y destino.
    const tpl = (await t.get(db.collection(`${C}/dispatchNotes`).where('destinationType', '==', 'CUSTOMER').limit(1))).docs[0];
    if (!tpl) throw new Error('No hay nota de cliente para comparar');
    const tplLine = (await t.get(tpl.ref.collection('lines').limit(1))).docs[0].data();
    const td = tpl.data(), noteWrites = out.writes.filter(w => w[2]);
    for (const w of noteWrites) w[1].destinationBranchId = td.destinationBranchId.replace(td.destinationCustomerId, w[2]);
    const lineW = out.writes.find(w => w[0].path.includes('dispatchNotes') && w[0].path.includes('/lines/'))[1];
    console.log('\nDestino:', noteWrites.map(w => w[1].destinationBranchId), 'plantilla', td.destinationBranchId, tplLine.priceSource);
    console.log('Campos de la plantilla que no escribo (quedan por defecto):', Object.keys(td).filter(k => !(k in noteWrites[0][1])).join(', '), '| línea:', Object.keys(tplLine).filter(k => !(k in lineW)).join(', '));
    console.log('\nLote:');
    lineDocs.forEach(d => console.log(`   ${d.data().productName}: ${d.data().plannedQuantity} -> ${d.data().plannedQuantity + (add[d.id] || 0)} (producido ${d.data().producedQuantity})`));
    if (APPLY) {
      fs.writeFileSync(path.join(__dirname, `backup_paches_clientes_${DAY}_${now}.json`), JSON.stringify({ lot, lines: out.lines }, null, 2));
      out.writes.forEach(([ref, data]) => t.create(ref, data));
      for (const [id, q] of Object.entries(add)) t.update(lotRef.collection('lines').doc(id), { plannedQuantity: FieldValue.increment(q), producedQuantity: FieldValue.increment(q) });
      t.update(lotRef, { sourceOrderIds: FieldValue.arrayUnion(...REQUESTS.map(([c]) => `pache_c_${c}_${DAY}`)), updatedAt: now });
    }
    return out;
  }, { maxAttempts: 3 });
  console.log(APPLY ? `\nAplicado: ${plan.writes.length} documentos nuevos.` : '\nVista previa, no se escribió nada.');
})().catch(e => { console.error('ABORTADO:', e.message); process.exit(1); });
