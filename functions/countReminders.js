/**
 * Cada 15 minutos: conteos de pan terminados (o con el cierre a medias) que llevan 30 minutos
 * sin cerrarse → aviso al Supervisor. Ver countUnclosed.js. Lo hace el servidor porque la
 * tablet de la sucursal puede estar ya apagada.
 */

const { onSchedule } = require("firebase-functions/v2/scheduler");
const { getFirestore } = require("firebase-admin/firestore");
const { isUnclosed, unclosedNotification } = require("./countUnclosed");

exports.avisarConteosSinCerrar = onSchedule(
  { schedule: "every 15 minutes", region: "us-central1", timeoutSeconds: 120 },
  async () => {
    const db = getFirestore();
    const now = Date.now();
    const empresas = await db.collection("companies").listDocuments();
    for (const empresa of empresas) {
      const snap = await empresa.collection("breadCounts").where("status", "==", "DRAFT").get();
      for (const doc of snap.docs) {
        if (!isUnclosed(doc.data(), now)) continue;
        try {
          // Primero la marca, en transacción: si dos ejecuciones se cruzan, solo una avisa.
          const won = await db.runTransaction(async (tx) => {
            const fresh = await tx.get(doc.ref);
            if (!isUnclosed(fresh.data(), now)) return false;
            tx.update(doc.ref, { unclosedNotifiedAt: now });
            return true;
          });
          if (!won) continue;
          const ref = empresa.collection("notifications").doc();
          await ref.set({ id: ref.id, ...unclosedNotification(doc.id, doc.data(), now) });
        } catch (e) {
          console.warn(`Conteo sin cerrar ${empresa.id}/${doc.id}:`, e.message);
        }
      }
    }
  }
);
