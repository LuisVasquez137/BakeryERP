/**
 * Solo lectura: qué está cargado para la tesorería (caja general, bancos, terminales POS, costos
 * fijos, sueldo del dueño, tipo de pago e IGSS de cada colaborador) y qué falta.
 * Uso (desde functions/): node tools/inspect-treasury-setup.js
 */
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const COMPANY = 'tiO54slG1n9sk6k2ePCD';
const ms = (v) => v == null ? 0 : (typeof v === 'number' ? v : (v.toMillis ? v.toMillis() : 0));
const day = (t) => t ? new Date(t - 6 * 3600e3).toISOString().slice(0, 10) : '-';
(async () => {
  const c = db.collection('companies').doc(COMPANY);
  console.log('== Sucursales');
  (await c.collection('branches').get()).docs.forEach((b) => console.log(' ', b.id, b.get('name'), b.get('active') === false ? '(inactiva)' : ''));
  console.log('== Cuentas de dinero (moneyAccounts)');
  (await c.collection('moneyAccounts').get()).docs.forEach((d) => console.log(' ', d.id, d.get('kind') || d.get('type'), d.get('name'), 'apertura', d.get('openingBalance'), day(ms(d.get('openingDate'))), d.get('active') === false ? '(archivada)' : ''));
  console.log('== Cuentas bancarias');
  (await c.collection('bankAccounts').get()).docs.forEach((d) => console.log(' ', d.id, d.get('bankName'), d.get('accountNumber'), d.get('holderName'), 'depósitos', d.get('receivesDeposits'), 'transferencias', d.get('receivesTransfers'), 'proveedores', d.get('paysSuppliers')));
  console.log('== Terminales POS');
  (await c.collection('posTerminals').get()).docs.forEach((d) => console.log(' ', d.get('name'), '|', d.get('branchName'), '| cuenta', d.get('bankAccountId') || d.get('depositAccountId'), '| %', JSON.stringify(d.get('ratePercents')), 'iva', JSON.stringify(d.get('vatPercents')), 'ret', JSON.stringify(d.get('retentionPercents')), 'renta', JSON.stringify(d.get('monthlyRents')), 'cajas', JSON.stringify(d.get('registerIds'))));
  console.log('== Sueldo del dueño');
  const s = await c.collection('treasurySettings').doc('main').get();
  console.log(' ', s.exists ? s.get('ownerSalary') : '(sin configurar)');
  console.log('== Costos fijos');
  (await c.collection('fixedBudget').get()).docs.forEach((d) => console.log(' ', d.get('name') || d.get('concept'), 'Q' + d.get('amount'), 'día', d.get('dueDay') || '-', d.get('branchId') || 'general', d.get('active') === false ? '(inactivo)' : ''));
  console.log('== Movimientos de tesorería');
  const mv = (await c.collection('treasuryMovements').get()).docs;
  const byType = {}; mv.forEach((m) => { byType[m.get('type')] = (byType[m.get('type')] || 0) + 1; });
  console.log(' ', mv.length, JSON.stringify(byType));
  console.log('== Colaboradores activos');
  const emps = (await c.collection('employees').get()).docs.filter((e) => e.get('active') !== false);
  for (const e of emps) {
    const pay = await e.ref.collection('private').doc('pay').get();
    const p = pay.exists ? pay.data() : {};
    console.log(' ', (e.get('name') || '').padEnd(28), '|', e.get('branchName') || e.get('branchId') || '-', '|', e.get('costCenter') || '-', '| tipo', p.paymentType || e.get('paymentType') || '(vacío)', '| salario', p.baseSalary ?? e.get('baseSalary') ?? '-', '| IGSS', p.igssAffiliated ?? '-', '| banco', p.bankAccount ? 'sí' : 'no');
  }
})();
