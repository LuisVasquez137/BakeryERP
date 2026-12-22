package com.bakery.erp.presentation.pos

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bakery.erp.domain.AuthRepository
import com.bakery.erp.domain.CashPickupRepository
import com.bakery.erp.domain.ConnectionStatus
import com.bakery.erp.model.CashPickupCode
import com.bakery.erp.model.User
import com.bakery.erp.model.cashPickupAdmins
import com.bakery.erp.model.needsPickupCode
import com.bakery.erp.model.receivesPickupCodes
import kotlin.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CashPickupUiState(
    val admins: List<User> = emptyList(),
    /** Quién se lleva el dinero. Null = todavía se está escogiendo. */
    val admin: User? = null,
    /** Código pedido para [admin]; vacío = no se ha mandado. */
    val requestId: String = "",
    /** A cuántos teléfonos les llegó: con 0 hay que decirle que abra la app. */
    val devices: Int = 0,
    /** [admin] ya demostró que es él: se puede anotar el monto. */
    val confirmed: Boolean = false,
    val isWorking: Boolean = false,
    val error: String? = null
)

/** Las dos puntas del código de retiro: la caja que lo pide y el administrador que lo recibe. */
class CashPickupViewModel(
    private val repository: CashPickupRepository,
    private val authRepository: AuthRepository
) : ViewModel() {

    // ── En la caja ───────────────────────────────────────────────────────────

    private val _uiState = MutableStateFlow(CashPickupUiState())
    val uiState: StateFlow<CashPickupUiState> = _uiState.asStateFlow()

    private var job: Job? = null

    /** Al abrir el diálogo: siempre desde cero, un retiro anterior no confirma el siguiente. */
    fun start(companyId: String) {
        _uiState.value = CashPickupUiState()
        work {
            val admins = cashPickupAdmins(authRepository.getUsersForOrg(companyId))
            _uiState.update { it.copy(admins = admins) }
        }
    }

    fun chooseAdmin(companyId: String, sessionId: String, admin: User, currentUser: User) {
        if (!needsPickupCode(admin, currentUser)) {
            _uiState.update { it.copy(admin = admin, confirmed = true, error = null) }
            return
        }
        requestCode(companyId, sessionId, admin)
    }

    fun resendCode(companyId: String, sessionId: String) {
        val admin = _uiState.value.admin ?: return
        requestCode(companyId, sessionId, admin)
    }

    private fun requestCode(companyId: String, sessionId: String, admin: User) = work {
        requireOnline()
        val r = repository.requestCode(companyId, admin.id, sessionId)
        _uiState.update { it.copy(admin = admin, requestId = r.requestId, devices = r.devices) }
    }

    fun verifyCode(companyId: String, code: String) {
        val s = _uiState.value
        val admin = s.admin ?: return
        work {
            requireOnline()
            repository.verifyCode(companyId, admin.id, s.requestId, code)
            _uiState.update { it.copy(confirmed = true) }
        }
    }

    /** Volver a escoger persona. */
    fun changeAdmin() {
        job?.cancel()
        _uiState.update { CashPickupUiState(admins = it.admins) }
    }

    private fun requireOnline() {
        if (!ConnectionStatus.isOnline.value) error("Hace falta internet para el código. Revisa la conexión de este equipo.")
    }

    /** Una sola cosa a la vez: lo nuevo cancela lo anterior y su respuesta ya no cuenta. */
    private fun work(block: suspend () -> Unit) {
        job?.cancel()
        _uiState.update { it.copy(isWorking = true, error = null) }
        job = viewModelScope.launch {
            try {
                block()
                _uiState.update { it.copy(isWorking = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _uiState.update { it.copy(isWorking = false, error = e.message ?: "No se pudo completar. Intenta de nuevo.") }
            }
        }
    }

    // ── En el teléfono del administrador ─────────────────────────────────────

    private val _incoming = MutableStateFlow<CashPickupCode?>(null)
    /** Código que esta cuenta tiene que escribir en la caja. Se va solo al usarse o vencer. */
    val incoming: StateFlow<CashPickupCode?> = _incoming.asStateFlow()

    private var incomingJob: Job? = null
    private var listeningUserId: String? = null
    private var dismissedRequestId: String? = null

    /**
     * Escucha los códigos de la cuenta con la que se entró (un solo documento). Es el respaldo
     * del push: iPhone y web no lo reciben, y en Android no suena con la app abierta.
     */
    fun listenForCodes(account: User?) {
        val userId = account?.takeIf { receivesPickupCodes(it) }?.id
        if (userId == listeningUserId && (userId == null || incomingJob?.isActive == true)) return
        listeningUserId = userId
        incomingJob?.cancel()
        _incoming.value = null
        if (userId == null) return
        incomingJob = viewModelScope.launch {
            repository.observeMyCode(userId)
                .catch { println("No se pudo escuchar el código de retiro: ${it.message}") }
                .collectLatest { code ->
                    val left = (code?.expiresAt ?: 0L) - Clock.System.now().toEpochMilliseconds()
                    if (code == null || left <= 0L || code.requestId == dismissedRequestId) {
                        _incoming.value = null
                    } else {
                        _incoming.value = code
                        delay(left)
                        _incoming.value = null
                    }
                }
        }
    }

    fun dismissIncoming() {
        dismissedRequestId = _incoming.value?.requestId
        _incoming.value = null
    }
}
