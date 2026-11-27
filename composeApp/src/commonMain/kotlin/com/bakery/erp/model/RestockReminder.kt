package com.bakery.erp.model

import com.bakery.erp.util.fmtTrim

/**
 * "Te queda poco" en el pedido de pan (nov 2026). Lo que se hace para existencia (pan molde,
 * miga, pirujo con ajo, rosca de panela, espumillas…) no va en el pedido de producción: la
 * sucursal lo pide por solicitud de traslado a la planta que lo guarda, y se les olvidaba. En el
 * paso de productos del pedido se le recuerda lo que tiene por debajo del mínimo del producto
 * ([Product.restockReminderBelow], 10 si no se configuró) y lo pide ahí mismo: al enviar el
 * pedido sale una solicitud por planta (`StockTransferViewModel.requestRestock`). No entra al
 * pedido de producción, así que nunca aparece en la lista del panadero.
 *
 * Si ya hay una solicitud abierta (pedida, sin enviar) con ese producto, se dice "Ya lo pediste"
 * en vez de ofrecerlo otra vez. Tests en `RestockReminderTest`.
 */
data class RestockReminder(
    val product: Product,
    val keeperPlantId: String,
    val keeperPlantName: String,
    val onHand: Double,
    val threshold: Double,
    /** Se pide sin cantidad: la planta decide cuánto manda (la miga). */
    val senderDecides: Boolean,
    /** Folio de la solicitud que ya lo pide, si hay una sin enviar. */
    val alreadyRequestedFolio: String? = null,
    /** Bolsas / cajitas en que se pide (vacío = en unidades). Ver `model/PackCount.kt`. */
    val packs: List<PackOption> = emptyList()
)

/** Mínimo por defecto cuando el producto no tiene uno configurado. */
const val DEFAULT_RESTOCK_REMINDER_BELOW = 10.0

/** Por debajo de cuánto se le recuerda a la sucursal. */
val Product.restockThreshold: Double
    get() = restockReminderBelow.takeIf { it > 0.0 } ?: DEFAULT_RESTOCK_REMINDER_BELOW

/** Se pide sin cantidad (la planta decide). La miga siempre: nadie sabe cuánto pan desabrido hubo. */
val Product.restockBySender: Boolean
    get() = restockSenderDecides || madeFromWaste

/**
 * Lo que [branch] tiene bajo el mínimo y se le pide a otra planta. [stockOf] = saldo de la
 * sucursal (null si nunca ha tenido ese producto). [openTransfers] = traslados de la sucursal;
 * solo cuentan los pedidos que van hacia ella y siguen sin enviar.
 *
 * Solo panadería (los paches tienen su propio pedido) y solo lo que la sucursal maneja: lo tiene
 * asignado o ya tuvo existencias alguna vez. La planta que lo guarda no se lo recuerda a sí misma:
 * ahí se hace en su propio pedido de producción.
 */
fun restockRemindersFor(
    branch: Branch,
    products: List<Product>,
    branches: List<Branch>,
    stockOf: (productId: String) -> Double?,
    openTransfers: List<StockTransfer>
): List<RestockReminder> {
    val pendingFolio = openTransfers
        .filter { it.isRequested && it.destinationBranchId == branch.id }
        .flatMap { t -> t.lines.filter { it.kind == StockTransferItemKind.PRODUCT }.map { it.itemId to t.folio } }
        .toMap()
    return products
        .filter {
            it.active && it.isMadeForStock && it.hasOwnFinishedStock &&
                ProductionArea.normalize(it.productionArea) == ProductionArea.BAKERY
        }
        .mapNotNull { p ->
            val keeper = keeperPlantsOf(p, branches).firstOrNull { it.id != branch.id } ?: return@mapNotNull null
            if (keeperPlantsOf(p, branches).any { it.id == branch.id }) return@mapNotNull null
            val stock = stockOf(p.id)
            if (stock == null && p.id !in branch.assignedProductIds) return@mapNotNull null
            val onHand = stock ?: 0.0
            if (onHand >= p.restockThreshold) return@mapNotNull null
            RestockReminder(
                product = p,
                keeperPlantId = keeper.id,
                keeperPlantName = keeper.name,
                onHand = onHand,
                threshold = p.restockThreshold,
                senderDecides = p.restockBySender,
                alreadyRequestedFolio = pendingFolio[p.id],
                packs = packOptionsFor(p.id, products)
            )
        }
        .sortedBy { it.product.name.lowercase() }
}

/**
 * Una solicitud por planta con lo elegido. [picks] = productId → cantidad (null = la planta
 * decide). Lo que no está en [reminders] o ya está pedido se ignora.
 */
fun restockRequestsFor(
    destination: Branch,
    reminders: List<RestockReminder>,
    picks: Map<String, Double?>,
    forDate: Long,
    trip: Int,
    /** productId → lo pedido en bolsas / cajitas; [picks] ya trae la suma en unidades. */
    packs: Map<String, List<PackCount>> = emptyMap()
): List<StockTransfer> =
    reminders
        .filter { it.alreadyRequestedFolio == null && it.product.id in picks }
        .mapNotNull { r ->
            val q = picks[r.product.id]
            when {
                r.senderDecides -> r to null
                q != null && q > 0.0 -> r to q
                else -> null
            }
        }
        .groupBy { it.first.keeperPlantId }
        .map { (plantId, items) ->
            StockTransfer(
                originBranchId = plantId,
                originBranchName = items.first().first.keeperPlantName,
                destinationBranchId = destination.id,
                destinationBranchName = destination.name,
                trip = trip,
                forDate = forDate,
                note = "Pedido junto con el pan",
                lines = items.map { (r, q) ->
                    val linePacks = if (q == null) emptyList() else packs[r.product.id].orEmpty()
                    StockTransferLine(
                        kind = StockTransferItemKind.PRODUCT,
                        itemId = r.product.id,
                        itemName = r.product.name,
                        unit = r.product.unit.ifBlank { "u" },
                        requestedQuantity = q ?: 0.0,
                        senderDecides = q == null,
                        unitCost = r.product.purchaseCost ?: 0.0,
                        requestedPacks = linePacks,
                        displayQuantity = packsLabel(linePacks)
                    )
                }
            )
        }

/** Una sucursal que le está pidiendo a la planta (solicitud sin enviar). */
data class PlantRequest(
    val branchName: String,
    val quantity: Double,
    /** Pidió sin cantidad: la planta decide (la miga). */
    val senderDecides: Boolean,
    /** Lo pedido en bolsas / cajitas, sumado por presentación (vacío = en unidades). */
    val packs: List<PackCount> = emptyList()
)

/**
 * "Te lo están pidiendo" en el pedido de la planta (23 nov 2026): lo que las sucursales le
 * piden por solicitud y la planta guarda para existencia. Le recuerda a la encargada de la planta
 * que lo mande a hacer, pero solo si con lo que tiene no alcanza: si después de mandar lo pedido
 * le queda menos de su mínimo ([shouldMake]). Si tiene de sobra no se le insiste.
 */
data class PlantDemand(
    val product: Product,
    /** Lo que la planta tiene de ESE producto (el pirujo con ajo, no el de mantequilla). */
    val onHand: Double,
    /** [Product.plantStockMinimum], o el mínimo de recordatorio si la planta no tiene uno. */
    val minimum: Double,
    val requests: List<PlantRequest>
) {
    val requestedTotal: Double get() = requests.sumOf { it.quantity }
    val leftAfterSending: Double get() = onHand - requestedTotal
    val shouldMake: Boolean get() = leftAfterSending < minimum
}

/**
 * Lo que le piden a [plantId] de [products] (los de existencia de su pedido), con su saldo.
 * Solo solicitudes que siguen sin enviar y salen de esa planta; varias de la misma sucursal se
 * suman. Ordenado por lo más urgente: lo que hay que hacer primero.
 */
fun plantDemandFor(
    plantId: String,
    products: List<Product>,
    openTransfers: List<StockTransfer>,
    stockOf: (productId: String) -> Double?
): List<PlantDemand> {
    val requested = openTransfers.filter {
        it.isRequested && it.originBranchId == plantId && it.destinationBranchId != plantId
    }
    return products.filter { it.isMadeForStock }.mapNotNull { p ->
        val requests = requested
            .mapNotNull { t ->
                val lines = t.lines.filter { it.kind == StockTransferItemKind.PRODUCT && it.itemId == p.id }
                if (lines.isEmpty()) null
                else t.destinationBranchName to lines
            }
            .groupBy { it.first }
            .map { (name, xs) ->
                val ls = xs.flatMap { it.second }
                PlantRequest(name, ls.sumOf { it.requestedQuantity }, ls.any { it.senderDecides }, sumPacks(ls.flatMap { it.requestedPacks }))
            }
            .sortedBy { it.branchName.lowercase() }
        if (requests.isEmpty()) return@mapNotNull null
        PlantDemand(
            product = p,
            onHand = stockOf(p.id) ?: 0.0,
            minimum = p.plantStockMinimum.takeIf { it > 0.0 } ?: p.restockThreshold,
            requests = requests
        )
    }.sortedWith(compareByDescending<PlantDemand> { it.shouldMake }.thenBy { it.leftAfterSending })
}

/** Las mismas presentaciones juntas: 2 cajitas + 1 cajita = 3 cajitas. */
private fun sumPacks(packs: List<PackCount>): List<PackCount> =
    packs.groupBy { it.productId }.map { (_, xs) -> xs.first().copy(count = xs.sumOf { it.count }) }

/** "Democracia 20 · Pacajá (lo que decidas)" o "Democracia 2 cajita x13 (26)". */
fun PlantDemand.requestsLabel(): String = requests.joinToString(" · ") {
    when {
        it.senderDecides && it.quantity <= 0.0 -> "${it.branchName} (lo que decidas)"
        it.packs.isNotEmpty() -> {
            val loose = (it.quantity - packTotalUnits(it.packs)).coerceAtLeast(0.0)
            "${it.branchName} ${packsLabel(it.packs, loose)} (${it.quantity.fmtTrim(1)})"
        }
        else -> "${it.branchName} ${it.quantity.fmtTrim(1)}"
    }
}

