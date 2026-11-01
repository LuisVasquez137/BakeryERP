package com.bakery.erp.model

/**
 * Reporte del cuadre del pan que se queda en la planta (oct 2026). Detalle en
 * `arquitectura/distribucion.md`, "Sacar a tienda y el cuadre del resto".
 *
 * Sale de la foto que guarda cada línea de la nota de la planta al contarse
 * ([DispatchNoteLine.plantBakerCount], `plantSentToBranches`, `plantCountedByName`): es con lo
 * que se comparó y se aceptó la diferencia. No se vuelve a armar con los lotes, que pueden
 * haber cambiado después, y así no hace falta leerlos. Las líneas sin esa foto (notas de antes
 * del cuadre) no entran: compararlas daría faltantes que nadie aceptó.
 */

/** Un pan contado en la planta en un turno. */
data class PlantCountRow(
    val productId: String,
    val productName: String,
    /** Null = el panadero no había contado cuando se contó el estante. */
    val bakerCount: Double?,
    val sentToBranches: Double,
    val pulledToCounter: Double,
    val onRack: Double,
    val countedByName: String
) {
    /** Positivo = sobra, negativo = falta. Null sin conteo del panadero. */
    val difference: Double?
        get() = bakerCount?.let {
            val d = sentToBranches + pulledToCounter + onRack - it
            if (kotlin.math.abs(d) < 0.5) 0.0 else d
        }
}

/** La nota de la planta de un turno: quién cerró, quién contó y cada pan. */
data class PlantCountShift(
    val noteId: String,
    val dayMillis: Long,
    val plantName: String,
    val shiftName: String,
    /** Quien cerró el empaque. Vacío mientras la nota siga en empaque. */
    val closedByName: String,
    val isClosed: Boolean,
    val rows: List<PlantCountRow>,
    /** Panes de la nota que todavía no se contaron con el cuadre. */
    val pendingCount: Int
) {
    val countedByNames: List<String> get() = rows.map { it.countedByName }.filter { it.isNotBlank() }.distinct()
    val shortUnits: Double get() = rows.sumOf { r -> r.difference?.takeIf { it < 0 }?.let { -it } ?: 0.0 }
    val surplusUnits: Double get() = rows.sumOf { r -> r.difference?.takeIf { it > 0 } ?: 0.0 }
    val rowsWithDifference: List<PlantCountRow> get() = rows.filter { (it.difference ?: 0.0) != 0.0 }
}

/** Un pan en todo el periodo: cuánto faltó y sobró, y en cuántos turnos. */
data class PlantCountProductTotal(
    val productId: String,
    val productName: String,
    val shortUnits: Double,
    val surplusUnits: Double,
    val shiftsWithDifference: Int
)

data class PlantCountReport(
    val shifts: List<PlantCountShift> = emptyList(),
    val byProduct: List<PlantCountProductTotal> = emptyList()
) {
    val shortUnits: Double get() = shifts.sumOf { it.shortUnits }
    val surplusUnits: Double get() = shifts.sumOf { it.surplusUnits }
    /** Panes contados sin conteo del panadero: no se pudieron comparar. */
    val uncomparedCount: Int get() = shifts.sumOf { s -> s.rows.count { it.bakerCount == null } }
}

/**
 * Arma el reporte con las notas del periodo (con líneas). Solo usa las notas de la propia
 * planta que no estén canceladas y las líneas contadas con el cuadre. [plantIds] null = todas.
 */
fun buildPlantCountReport(notes: List<DispatchNote>, plantIds: Set<String>? = null): PlantCountReport {
    val shifts = notes
        .filter { it.isSelfDispatch && it.status != DispatchStatus.CANCELLED }
        .filter { plantIds == null || it.originBranchId in plantIds }
        .mapNotNull { note ->
            val counted = note.lines.filter { it.plantCountedByName.isNotBlank() }
            if (counted.isEmpty()) return@mapNotNull null
            val isClosed = note.status != DispatchStatus.DRAFT
            PlantCountShift(
                noteId = note.id,
                dayMillis = note.productionDate,
                plantName = note.originBranchName,
                shiftName = note.shiftName,
                closedByName = if (isClosed) note.packedByUserName else "",
                isClosed = isClosed,
                rows = counted.map { l ->
                    PlantCountRow(
                        productId = l.productId,
                        productName = l.productName,
                        bakerCount = l.plantBakerCount,
                        sentToBranches = l.plantSentToBranches,
                        pulledToCounter = l.counterPulledQuantity,
                        onRack = (l.packedQuantity - l.counterPulledQuantity).coerceAtLeast(0.0),
                        countedByName = l.plantCountedByName
                    )
                }.sortedBy { it.productName },
                pendingCount = note.lines.size - counted.size
            )
        }
        .sortedWith(compareByDescending<PlantCountShift> { it.dayMillis }.thenBy { it.plantName }.thenBy { it.shiftName })

    val byProduct = shifts.flatMap { it.rows }
        .groupBy { it.productId }
        .map { (pid, rows) ->
            PlantCountProductTotal(
                productId = pid,
                productName = rows.first().productName,
                shortUnits = rows.sumOf { r -> r.difference?.takeIf { it < 0 }?.let { -it } ?: 0.0 },
                surplusUnits = rows.sumOf { r -> r.difference?.takeIf { it > 0 } ?: 0.0 },
                shiftsWithDifference = rows.count { (it.difference ?: 0.0) != 0.0 }
            )
        }
        .filter { it.shiftsWithDifference > 0 }
        // Lo que más falta primero: es lo que el dueño viene a buscar.
        .sortedWith(compareByDescending<PlantCountProductTotal> { it.shortUnits }.thenByDescending { it.surplusUnits })

    return PlantCountReport(shifts, byProduct)
}
