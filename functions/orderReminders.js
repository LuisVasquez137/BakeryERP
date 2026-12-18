/**
 * De lunes a sábado a las 7:30 de la noche: aviso a las sucursales que no han mandado su pedido
 * de pan a la planta. Ver orderMissing.js. El domingo no se pide (el del lunes entra el sábado).
 */

const { onSchedule } = require("firebase-functions/v2/scheduler");
const { getFirestore } = require("firebase-admin/firestore");
const { HISTORY_MS, dayKey, missingBranches, missingOrdersNotification } = require("./orderMissing");

/** Plantas con recordatorio. Bombero (Sabropan); para otra planta basta agregarla aquí. */
const PLANTS = [
  { companyId: "tiO54slG1n9sk6k2ePCD", id: "47824fd8d75f146b360080b66951ae99", name: "Bombero" },
];

exports.avisarPedidosFaltantes = onSchedule(
  { schedule: "30 19 * * 1-6", timeZone: "America/Guatemala", region: "us-central1", timeoutSeconds: 120 },
  async () => {
    const db = getFirestore();
    const now = Date.now();
    for (const plant of PLANTS) {
      const company = db.collection("companies").doc(plant.companyId);
      try {
        const snap = await company.collection("productionOrders").where("createdAt", ">=", now - HISTORY_MS).get();
        const missing = missingBranches(snap.docs.map((d) => d.data()), plant.id, now);
        if (missing.length === 0) continue;
        // Id fijo por día: si el programador repite la ejecución, `create` falla y no suena dos veces.
        const id = `pedido_falta_${plant.id}_${dayKey(now)}`;
        await company.collection("notifications").doc(id)
          .create({ id, ...missingOrdersNotification(missing, plant, now) });
      } catch (e) {
        console.warn(`Pedidos faltantes ${plant.name}:`, e.message);
      }
    }
  }
);
