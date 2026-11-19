package com.bakery.erp.presentation.pos

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bakery.erp.domain.CustomerDepositRepository
import com.bakery.erp.domain.CustomerOrderRepository
import com.bakery.erp.domain.StockTransferRepository
import com.bakery.erp.model.PickupReminder
import com.bakery.erp.model.PickupUrgency
import com.bakery.erp.model.StockTransfer
import com.bakery.erp.model.buildPickupReminders
import com.bakery.erp.model.isForToday
import com.bakery.erp.model.pickupUrgency
import com.bakery.erp.model.transferNagDue
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import com.bakery.erp.util.offMain
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.Instant

/** Qué aviso está abierto en la caja. Uno a la vez: nunca se encima a otro ni al cobro. */
sealed interface PosReminderDialog {
    /** Al abrir la caja (una vez por turno y día): lo de hoy y lo que viene en camino. */
    data class Opening(val pickups: List<PickupReminder>, val transfers: List<StockTransfer>) : PosReminderDialog
    /** Después de una venta: hay un traslado sin recibir. */
    data class TransferNag(val transfers: List<StockTransfer>) : PosReminderDialog
    /** Después de una venta: alguien recoge en la próxima hora. */
    data class PickupSoon(val pickups: List<PickupReminder>) : PosReminderDialog
}

data class PosRemindersUiState(
    val pickups: List<PickupReminder> = emptyList(),
    val incomingTransfers: List<StockTransfer> = emptyList(),
    val nowMillis: Long = 0L,
    val dialog: PosReminderDialog? = null
)

/**
 * Recordatorios de la caja (ver `model/PosReminders.kt`): escucha en vivo los anticipos, los
 * pedidos y los traslados de la sucursal, y decide cuándo interrumpir.
 *
 * Cuándo se avisó vive en memoria de este aparato y no en Firestore: "Más tarde" es de la cajera
 * que está en esta caja; si en otra caja ya lo recibieron, el traslado desaparece de las dos.
 * Es un ViewModel compartido (`AppViewModels`): ir a recibir el traslado y volver no reinicia
 * la cuenta de los 30 minutos.
 */
class PosRemindersViewModel(
    private val depositRepository: CustomerDepositRepository,
    private val customerOrderRepository: CustomerOrderRepository,
    private val stockTransferRepository: StockTransferRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(PosRemindersUiState())
    val uiState: StateFlow<PosRemindersUiState> = _uiState.asStateFlow()

    private val timeZone = TimeZone.currentSystemDefault()
    private var job: Job? = null
    private var watching: Pair<String, String>? = null
    private var sessionId: String = ""

    /** Traslado → cuándo se avisó por última vez en esta caja. */
    private val transferNaggedAt = mutableMapOf<String, Long>()
    /** Encargos de los que ya se avisó "recoge en la próxima hora". */
    private val soonAlerted = mutableSetOf<String>()
    /** "sesión|día" en que ya salió el aviso de apertura. */
    private val openingShown = mutableSetOf<String>()

    private fun now() = Clock.System.now().toEpochMilliseconds()

    /** Empieza a escuchar la sucursal de la caja. Repetirlo con lo mismo no hace nada. */
    fun start(companyId: String, branchId: String, sessionId: String) {
        if (companyId.isBlank() || branchId.isBlank()) return
        this.sessionId = sessionId
        if (watching == companyId to branchId && job?.isActive == true) {
            maybeShowOpening()
            return
        }
        job?.cancel()
        watching = companyId to branchId
        _uiState.value = PosRemindersUiState()
        val deposits = depositRepository.observeOpen(companyId).offMain().catch { emit(emptyList()) }
        val orders = customerOrderRepository.observeForDeliveryBranch(companyId, branchId).offMain().catch { emit(emptyList()) }
        val transfers = stockTransferRepository.observeIncoming(companyId, branchId).offMain().catch { emit(emptyList()) }
        // El reloj mueve la urgencia sola ("en una hora" → "atrasado") aunque nada cambie en Firestore.
        val ticker = flow { while (true) { emit(now()); delay(30_000) } }
        job = viewModelScope.launch {
            var first = true
            combine(deposits, orders, transfers, ticker) { d, o, t, now ->
                Triple(buildPickupReminders(d, o, branchId, now, timeZone), t, now)
            }.collect { (pickups, incoming, now) ->
                _uiState.update { s ->
                    s.copy(
                        pickups = pickups, incomingTransfers = incoming, nowMillis = now,
                        dialog = s.dialog?.refreshed(pickups, incoming)
                    )
                }
                if (first) { first = false; maybeShowOpening() }
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        watching = null
        _uiState.value = PosRemindersUiState()
    }

    /**
     * Terminó una venta (se cerró el aviso de venta exitosa): si toca, sale UN aviso. Primero el
     * traslado (es inventario que se está vendiendo sin estar en el sistema), después la hora
     * de un encargo.
     */
    fun onSaleFinished() {
        val s = _uiState.value
        if (s.dialog != null) return
        val now = now()
        if (transferNagDue(s.incomingTransfers, transferNaggedAt, now)) {
            s.incomingTransfers.forEach { transferNaggedAt[it.id] = now }
            _uiState.update { it.copy(dialog = PosReminderDialog.TransferNag(s.incomingTransfers)) }
            return
        }
        val soon = s.pickups.filter {
            it.key !in soonAlerted && pickupUrgency(it, now, timeZone) == PickupUrgency.SOON
        }
        if (soon.isNotEmpty()) {
            soonAlerted += soon.map { it.key }
            _uiState.update { it.copy(dialog = PosReminderDialog.PickupSoon(soon)) }
        }
    }

    /** "Más tarde" o cerrar: el traslado vuelve a avisar en 30 minutos, contados desde ahora. */
    fun dismissDialog() {
        val now = now()
        (_uiState.value.dialog as? PosReminderDialog.TransferNag)?.transfers?.forEach { transferNaggedAt[it.id] = now }
        _uiState.update { it.copy(dialog = null) }
    }

    /** Encargos que ya pasaron de hora sin entregarse: se avisan al cerrar caja. */
    fun overduePickups(): List<PickupReminder> {
        val now = now()
        return _uiState.value.pickups.filter { pickupUrgency(it, now, timeZone) == PickupUrgency.OVERDUE }
    }

    private fun maybeShowOpening() {
        val s = _uiState.value
        if (s.dialog != null || s.nowMillis == 0L) return
        val day = Instant.fromEpochMilliseconds(s.nowMillis).toLocalDateTime(timeZone).date
        val key = "$sessionId|$day"
        if (key in openingShown) return
        val today = s.pickups.filter { pickupUrgency(it, s.nowMillis, timeZone).isForToday }
        if (today.isEmpty() && s.incomingTransfers.isEmpty()) return
        openingShown += key
        // Lo que sale en la apertura ya está avisado: la primera venta no repite el traslado.
        s.incomingTransfers.forEach { transferNaggedAt[it.id] = s.nowMillis }
        _uiState.update { it.copy(dialog = PosReminderDialog.Opening(today, s.incomingTransfers)) }
    }

    /** Si mientras está abierto otra caja recibió el traslado o entregó el encargo, se quita de ahí. */
    private fun PosReminderDialog.refreshed(pickups: List<PickupReminder>, incoming: List<StockTransfer>): PosReminderDialog? {
        val pickupKeys = pickups.map { it.key }.toSet()
        val transferIds = incoming.map { it.id }.toSet()
        return when (this) {
            is PosReminderDialog.Opening -> copy(
                pickups = this.pickups.filter { it.key in pickupKeys },
                transfers = transfers.filter { it.id in transferIds }
            ).takeIf { it.pickups.isNotEmpty() || it.transfers.isNotEmpty() }
            is PosReminderDialog.TransferNag -> copy(transfers = transfers.filter { it.id in transferIds })
                .takeIf { it.transfers.isNotEmpty() }
            is PosReminderDialog.PickupSoon -> copy(pickups = this.pickups.filter { it.key in pickupKeys })
                .takeIf { it.pickups.isNotEmpty() }
        }
    }
}
