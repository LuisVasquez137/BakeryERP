/** 13 nov 2026: Jardines y La Esperanza piden paches; apunta cada uno a su cuenta de crédito. */
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const C = 'companies/tiO54slG1n9sk6k2ePCD';
const PAIRS = [['ulIVxGcza4sEpkWxNUoR', 'urJh3jIIXKkI3OicXAxj'], ['7JLNxER0JbqNZVQ27B7l', 'zUyuyUF7dXuGdOgTgtXZ']];
(async () => {
  for (const [cust, acc] of PAIRS) {
    await db.doc(`${C}/externalCustomers/${cust}`).update({ ordersPaches: true, creditAccountId: acc, updatedAt: Date.now() });
    console.log('ok', (await db.doc(`${C}/externalCustomers/${cust}`).get()).data().name);
  }
})();
