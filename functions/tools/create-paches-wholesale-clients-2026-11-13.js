/**
 * 13 nov 2026: dos tiendas que no son de la empresa piden paches (los lleva el repartidor, a
 * crédito). Crea la lista "Paches mayoreo" (escalón Q11→Q9, Q16→Q14), los revendedores Jardines y
 * La Esperanza (entrega a domicilio, sucursal Bombero) y su cuenta de crédito. No duplica: si ya
 * existe algo con ese nombre, lo deja.
 */
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const C = 'companies/tiO54slG1n9sk6k2ePCD';
const BOMBERO = '47824fd8d75f146b360080b66951ae99';
const CLIENTS = [{ name: 'Jardines', phone: '+50277670488' }, { name: 'La Esperanza', phone: '+50259400661' }];
const norm = s => (s || '').trim().toLowerCase();
(async () => {
  const now = Date.now();
  const lists = (await db.collection(`${C}/priceLists`).get()).docs;
  let list = lists.find(d => norm(d.data().name) === 'paches mayoreo');
  let listId;
  if (list) { listId = list.id; console.log('Lista ya existe', listId); }
  else {
    const ref = db.collection(`${C}/priceLists`).doc(); listId = ref.id;
    await ref.set({ id: ref.id, name: 'Paches mayoreo', type: 'CUSTOM', isDefault: false, active: true,
      priceFactor: null, notes: 'Tiendas que no son de la empresa: pache Q11 a Q9, Q16 a Q14',
      priceStepPublicPrices: [11, 16], priceStepListPrices: [9, 14], createdAt: now, updatedAt: now });
    console.log('Lista creada', listId);
  }
  const customers = (await db.collection(`${C}/externalCustomers`).get()).docs;
  const accounts = (await db.collection(`${C}/creditAccounts`).get()).docs;
  for (const c of CLIENTS) {
    if (customers.some(d => norm(d.data().name) === norm(c.name))) console.log('Revendedor ya existe', c.name);
    else {
      const ref = db.collection(`${C}/externalCustomers`).doc();
      await ref.set({ id: ref.id, name: c.name, businessName: c.name, type: 'RESELLER', registrationStatus: 'ACTIVE',
        active: true, linkedUserId: '', phone: c.phone, phoneAlt: '', email: '', taxId: '', address: '',
        deliveryAddressReference: '', deliveryLatitude: null, deliveryLongitude: null, deliveryMode: 'DELIVERY',
        preferredBranchId: BOMBERO, preferredBranchName: 'Bombero', preferredPickupTime: '',
        assignedProducingBranchId: '', assignedProducingBranchName: '', assignedShiftId: '', assignedShiftName: '',
        priceListId: listId, priceListName: 'Paches mayoreo', notes: 'Pide paches; los lleva el repartidor, a crédito',
        createdAt: now, updatedAt: now });
      console.log('Revendedor creado', c.name, ref.id);
    }
    if (accounts.some(d => norm(d.data().name) === norm(c.name))) console.log('Cuenta ya existe', c.name);
    else {
      const ref = db.collection(`${C}/creditAccounts`).doc();
      await ref.set({ id: ref.id, type: 'PERSON', name: c.name, taxId: '', phone: c.phone,
        notes: 'Tienda que pide paches', employeeId: '', active: true, cashDiscountEligible: false,
        personIds: [], personNames: [], personDocuments: [], personPhones: [], personActive: [],
        balance: 0, lastMovementAt: 0, openChargeDates: [], openChargeAmounts: [], createdAt: now, updatedAt: now });
      console.log('Cuenta de crédito creada', c.name, ref.id);
    }
  }
})();
