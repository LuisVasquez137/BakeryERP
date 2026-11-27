package com.bakery.erp.presentation.audit

import androidx.compose.ui.graphics.Color
import com.bakery.erp.model.AuditStatus
import com.bakery.erp.model.BranchAuditRow
import com.bakery.erp.model.JourneyStepKind
import com.bakery.erp.model.JourneyTone
import com.bakery.erp.ui.theme.BrandColors
import com.bakery.erp.ui.theme.ChipTone
import com.bakery.erp.util.fmtTrim
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.math.abs
import kotlin.time.Instant

private val DAYS = listOf("lunes", "martes", "miércoles", "jueves", "viernes", "sábado", "domingo")
private val MONTHS = listOf("", "ene", "feb", "mar", "abr", "may", "jun", "jul", "ago", "sep", "oct", "nov", "dic")

/** "miércoles 26 nov" */
internal fun auditDateLabel(date: LocalDate): String =
    "${DAYS[date.dayOfWeek.ordinal]} ${date.dayOfMonth} ${MONTHS[date.monthNumber]}"

/** "12:34" en la hora del teléfono. */
internal fun hourLabel(millis: Long): String {
    val t = Instant.fromEpochMilliseconds(millis).toLocalDateTime(TimeZone.currentSystemDefault())
    return "${t.hour.toString().padStart(2, '0')}:${t.minute.toString().padStart(2, '0')}"
}

/** "−7", "+3", "−2 canastas". */
internal fun signedUnits(value: Double, kind: JourneyStepKind? = null): String {
    val unit = if (kind == JourneyStepKind.BASKETS) (if (abs(value) == 1.0) " canasta" else " canastas") else ""
    return (if (value > 0) "+" else "−") + abs(value).fmtTrim(1) + unit
}

internal fun statusColor(row: BranchAuditRow): Color = when {
    row.isReviewed && !row.changedSinceReview -> BrandColors.MutedSlate
    row.status == AuditStatus.PROBLEM -> BrandColors.Danger
    row.status == AuditStatus.IN_PROGRESS -> BrandColors.Purple
    row.status == AuditStatus.OK -> BrandColors.Success
    else -> BrandColors.ChartMuted
}

internal fun toneColor(tone: JourneyTone): Color = when (tone) {
    JourneyTone.OK -> BrandColors.Success
    JourneyTone.SHORT -> BrandColors.Danger
    JourneyTone.EXTRA -> BrandColors.Info
    JourneyTone.ADJUSTED -> BrandColors.AccentDeep
    JourneyTone.PENDING -> BrandColors.Purple
    JourneyTone.NO_DATA -> BrandColors.ChartMuted
}

/** Color de TEXTO para el tono: los rellenos claros no aguantan letra. */
internal fun toneTextColor(tone: JourneyTone): Color = when (tone) {
    JourneyTone.SHORT -> BrandColors.ErrorText
    JourneyTone.OK -> BrandColors.SuccessDeep
    JourneyTone.NO_DATA -> BrandColors.MutedSlate
    else -> toneColor(tone)
}

internal fun toneChip(tone: JourneyTone): ChipTone = when (tone) {
    JourneyTone.OK -> ChipTone.SUCCESS
    JourneyTone.SHORT -> ChipTone.DANGER
    JourneyTone.EXTRA -> ChipTone.INFO
    JourneyTone.ADJUSTED -> ChipTone.ATTENTION
    JourneyTone.PENDING -> ChipTone.PROGRESS
    JourneyTone.NO_DATA -> ChipTone.NEUTRAL
}

internal fun toneLabel(tone: JourneyTone): String = when (tone) {
    JourneyTone.OK -> "Cuadra"
    JourneyTone.SHORT -> "Faltó"
    JourneyTone.EXTRA -> "Sobró"
    JourneyTone.ADJUSTED -> "Ajustado"
    JourneyTone.PENDING -> "En curso"
    JourneyTone.NO_DATA -> "Sin dato"
}

/** Qué compara cada paso, dicho como lo diría el dueño. */
internal fun explainStep(kind: JourneyStepKind): String = when (kind) {
    JourneyStepKind.ORDERED -> "Lo que pidió la sucursal ese día."
    JourneyStepKind.IN_LOT -> "Lo que la planta le asignó al armar el lote. Si cambia es una decisión de la planta " +
        "(bandejas completas, \"No hacer\", mínimo de amasada), no pan perdido."
    JourneyStepKind.PACKED -> "Lo que salió del empaque contra lo asignado. Producción = no salió del horno; " +
        "empaque = se horneó pero no se mandó."
    JourneyStepKind.BASKETS -> "Canastas que salieron contra las que firmó la sucursal. Si llegaron todas, " +
        "lo que falte al contar se perdió dentro de la canasta, no en el camión."
    JourneyStepKind.COUNTED -> "Lo que contó la encargada al recibir contra lo empacado."
    JourneyStepKind.IN_STOCK -> "Lo que entró de verdad al inventario contra lo contado. Siempre debería ser igual."
}
