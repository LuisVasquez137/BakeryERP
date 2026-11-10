/**
 * Pan asignado después de que el platillo ya se vendió (oct 2026).
 *
 * Un platillo nuevo de ComandaYa aparece en "Pan en platillos" recién cuando llega su primera
 * cuenta, y para entonces el servidor ya leyó la configuración (vacía): esa primera orden no
 * descontaba pan. Pasó con la primera dona de Democracia el 28 oct.
 *
 * Ahora, al cambiar el pan de un platillo, las cuentas **del día** que lo traen se ponen al
 * día con la configuración nueva. Corregir = escribir la diferencia: lo ya descontado se lee
 * del Kardex de cada cuenta (no de `appliedBread`, que las cuentas recibidas antes del 29 oct
 * perdieron) y solo se aplica lo que falta, o se devuelve lo que sobra. Disparar dos veces con
 * la misma configuración no hace nada.
 *
 * Solo el día de hoy: el conteo de días ya cerrados no se toca.
 */

const { onDocumentWritten } = require("firebase-functions/v2/firestore");
const { getFirestore } = require("firebase-admin/firestore");

const { breadNeedFor, groupNeedFor, sameGroupNeed, breadDelta, dishIdsOf, breadFromMovements, breadConfigChanged } = require("./restaurantBread");
const { businessDayOf, applyBreadDelta, loadConfig } = require("./externalSales");

/** Cuentas que ya no cuentan: canceladas antes de recibirse o anuladas en caja. */
const SKIP_STATUSES = ["CANCELLED", "VOIDED"];

exports.applyDishBreadToToday = onDocumentWritten(
  { document: "companies/{companyId}/restaurantDishes/{dishId}", region: "us-central1" },
  async (event) => {
    const before = event.data.before.exists ? event.data.before.data() : null;
    const after = event.data.after.exists ? event.data.after.data() : null;
    // Lo que escribe el servidor al ver llegar un platillo (nombre, última vez) no cambia el pan.
    if (!after || !breadConfigChanged(before, after)) return;

    const db = getFirestore();
    const { companyId, dishId } = event.params;
    const config = await loadConfig(db);
    const today = businessDayOf(Date.now(), config.timeZone || "America/Guatemala");

    const salesSnap = await db.collection(`companies/${companyId}/sales`)
      .where("createdAt", ">=", today.startMillis).get();
    const candidates = salesSnap.docs.filter((s) => {
      const x = s.data();
      return x.externalId && !SKIP_STATUSES.includes(x.status);
    });

    let touched = 0;
    for (const saleDoc of candidates) {
      const linesSnap = await saleDoc.ref.collection("lines").get();
      const lines = linesSnap.docs.map((d) => d.data());
      if (!lines.some((l) => l.productId === dishId)) continue;

      // La cuenta entera con la configuración vigente de cada platillo que trae.
      const ids = dishIdsOf(lines);
      const dishSnaps = await db.getAll(...ids.map((id) => db.doc(`companies/${companyId}/restaurantDishes/${id}`)));
      const dishes = {};
      dishSnaps.forEach((s) => { if (s.exists) dishes[s.id] = s.data(); });
      dishes[dishId] = after;
      const need = breadNeedFor(lines, dishes);
      // Pan de grupo: solo se reescribe el encabezado; el conteo de esta noche lo reparte.
      const groupNeed = groupNeedFor(lines, dishes);

      const sale = saleDoc.data();
      const branchId = sale.branchId;
      const movementsQuery = db.collection(`companies/${companyId}/finishedMovements`)
        .where("referenceId", "==", saleDoc.id)
        .where("type", "==", "CONSUMO_RESTAURANTE");

      const changed = await db.runTransaction(async (tx) => {
        const fresh = await tx.get(saleDoc.ref);
        if (!fresh.exists || SKIP_STATUSES.includes(fresh.data().status)) return false;
        const applied = breadFromMovements((await tx.get(movementsQuery)).docs.map((d) => d.data()));
        const delta = breadDelta(applied, need);
        const pids = Object.keys(delta);
        const freshData = fresh.data();
        const groupChanged = !sameGroupNeed(
          { groupIds: freshData.restaurantGroupIds, groupUnits: freshData.restaurantGroupUnits }, groupNeed);
        if (!pids.length) {
          if (!groupChanged) return false;
          tx.update(saleDoc.ref, { restaurantGroupIds: groupNeed.groupIds, restaurantGroupUnits: groupNeed.groupUnits });
          return true;
        }

        // Costo de referencia, igual que al llegar la cuenta.
        const stockSnaps = await tx.getAll(...pids.map((pid) => db.doc(`companies/${companyId}/finishedStocks/${branchId}_${pid}`)));
        const prevApplied = fresh.data().appliedBread || {};
        const costs = {};
        for (const pid of Object.keys(prevApplied)) costs[pid] = Number(prevApplied[pid].unitCost) || 0;
        stockSnaps.forEach((s, i) => {
          if (s.exists) costs[pids[i]] = Number(s.data().avgUnitCost) || 0;
          delta[pids[i]].unitCost = costs[pids[i]] ?? 0;
        });

        applyBreadDelta(tx, db, companyId, delta, {
          branchId,
          branchName: sale.branchName || "",
          saleId: saleDoc.id,
          label: `restaurante, orden ${sale.externalOrderNumber || saleDoc.id} (pan asignado después)`
        });
        // Copia en la cuenta, para que un reenvío de ComandaYa antes de recibirse aplique la
        // diferencia contra esto y no vuelva a descontar.
        const appliedBread = {};
        for (const [pid, n] of Object.entries(need)) {
          appliedBread[pid] = { qty: n.qty, name: n.name, unitCost: costs[pid] ?? 0 };
        }
        // `update` reemplaza el mapa entero: un pan que se quitó del platillo no queda colgado.
        tx.update(saleDoc.ref, {
          appliedBread,
          restaurantGroupIds: groupNeed.groupIds,
          restaurantGroupUnits: groupNeed.groupUnits
        });
        return true;
      });
      if (changed) touched++;
    }

    console.log(`applyDishBreadToToday: ${after.dishName || dishId} → ${touched} cuenta(s) de hoy puestas al día`);
  }
);
