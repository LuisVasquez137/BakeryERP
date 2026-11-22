/**
 * Cada hora: traslados que a los 2 días de cuando los tenían que recibir siguen sin recibirse
 * → aviso al dueño.
 * Ver transferOverdue.js. Lo hace el servidor y no la caja porque tiene que pasar aunque
 * ninguna tablet de la sucursal esté abierta.
 */

const { onSchedule } = require("firebase-functions/v2/scheduler");
const { getFirestore } = require("firebase-admin/firestore");
const { isOverdue, overdueNotification } = require("./transferOverdue");

exports.avisarTrasladosSinRecibir = onSchedule(
  { schedule: "every 60 minutes", region: "us-central1", timeoutSeconds: 120 },
  async () => {
    const db = getFirestore();
    const now = Date.now();
    const empresas = await db.collection("companies").listDocuments();
    for (const empresa of empresas) {
      // Igualdad sola: usa el índice automático.
      const snap = await empresa.collection("stockTransfers").where("status", "==", "IN_TRANSIT").get();
      for (const doc of snap.docs) {
        const t = doc.data();
        if (!isOverdue(t, now)) continue;
        try {
          // Primero la marca, en transacción: si dos ejecuciones se cruzan, solo una avisa.
          const won = await db.runTransaction(async (tx) => {
            const fresh = await tx.get(doc.ref);
            if (!isOverdue(fresh.data(), now)) return false;
            tx.update(doc.ref, { overdueNotifiedAt: now });
            return true;
          });
          if (!won) continue;
          const ref = empresa.collection("notifications").doc();
          await ref.set({ id: ref.id, ...overdueNotification(doc.id, t, now) });
        } catch (e) {
          console.warn(`Traslado sin recibir ${empresa.id}/${doc.id}:`, e.message);
        }
      }
    }
  }
);
