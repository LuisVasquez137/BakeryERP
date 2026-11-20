package com.bakery.erp.presentation.notifications

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bakery.erp.domain.NotificationRepository
import com.bakery.erp.domain.PushTokenProvider
import com.bakery.erp.model.AppNotification
import com.bakery.erp.model.User
import com.bakery.erp.model.isReadBy
import com.bakery.erp.model.isVisibleTo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class NotificationUiState(
    /** Ya filtrados por sucursal y permiso del usuario actual. */
    val notifications: List<AppNotification> = emptyList(),
    val unreadCount: Int = 0,
    val isLoading: Boolean = false,
    val error: String? = null
)

class NotificationViewModel(
    private val notificationRepository: NotificationRepository,
    private val pushTokenProvider: PushTokenProvider
) : ViewModel() {

    private val _uiState = MutableStateFlow(NotificationUiState())
    val uiState: StateFlow<NotificationUiState> = _uiState.asStateFlow()

    private var observationJob: Job? = null
    private var observedCompanyId: String? = null
    private var currentUser: User? = null
    private var latest: List<AppNotification> = emptyList()
    private var registeredDeviceKey: Pair<String, String>? = null

    /**
     * Suscribe la campana. Un solo listener por organización: el filtro por
     * sucursal/permiso es en memoria porque un aviso puede apuntar a varias
     * sucursales y Firestore no cruza array-contains con permiso en una consulta.
     */
    fun observe(companyId: String, user: User) {
        if (companyId.isEmpty()) return
        currentUser = user
        // Un listener por EMPRESA, no por usuario: en las tablets de sucursal el usuario cambia
        // con cada PIN, y reabrir el listener releía los avisos con cada cambio de cajera.
        // Cambiar de persona solo vuelve a filtrar lo que ya está en memoria.
        if (observedCompanyId == companyId && observationJob?.isActive == true) {
            publish()
            return
        }
        observedCompanyId = companyId
        observationJob?.cancel()
        observationJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            notificationRepository.observeNotifications(companyId)
                // Decodificar los avisos fuera del hilo de UI.
                .flowOn(Dispatchers.Default)
                .catch { err -> _uiState.update { it.copy(error = err.message, isLoading = false) } }
                .collect { all ->
                    latest = all
                    publish()
                }
        }
    }

    /** Filtra los avisos de la empresa para la persona que está usando el equipo ahora. */
    private fun publish() {
        val user = currentUser ?: return
        // El propio autor no recibe su aviso: ya sabe lo que hizo.
        val mine = latest
            .filter { it.createdByUserId != user.id }
            .filter { it.isVisibleTo(user) }
        _uiState.update {
            it.copy(
                notifications = mine,
                unreadCount = mine.count { n -> !n.isReadBy(user.id) },
                isLoading = false
            )
        }
    }

    fun stopObserving() {
        observationJob?.cancel()
        observationJob = null
    }

    fun markAsRead(companyId: String, notificationId: String, userId: String) {
        viewModelScope.launch {
            runCatching { notificationRepository.markAsRead(companyId, notificationId, userId) }
        }
    }

    /** (aviso, persona) que ya se están marcando: la pestaña Avisos lo pide cada vez que llega uno. */
    private val marking = mutableSetOf<Pair<String, String>>()

    fun markAllAsRead(companyId: String, userId: String) {
        val unread = _uiState.value.notifications
            .filter { !it.isReadBy(userId) }
            .map { it.id }
            .filter { (it to userId) !in marking }
        if (unread.isEmpty()) return
        marking += unread.map { it to userId }
        viewModelScope.launch {
            runCatching { notificationRepository.markAllAsRead(companyId, unread, userId) }
            // Si falló, el siguiente intento lo vuelve a pedir.
            marking -= unread.map { it to userId }.toSet()
        }
    }

    /**
     * Asocia este dispositivo al usuario para que le lleguen los push. Se llama
     * en cada login: el token de FCM puede rotar (reinstalación, limpieza de
     * datos) y re-registrarlo sobreescribe el doc en vez de duplicarlo.
     *
     * Silencioso a propósito — que el push no esté disponible no es un error que
     * el usuario deba ver; los avisos siguen llegando a la campana.
     */
    fun registerCurrentDevice(companyId: String, userId: String) {
        if (companyId.isEmpty() || userId.isEmpty()) return
        // Una vez por sesión basta: el token no cambia por volver a Home.
        val key = companyId to userId
        if (registeredDeviceKey == key) return
        viewModelScope.launch {
            val token = runCatching { pushTokenProvider.currentToken() }.getOrNull() ?: return@launch
            runCatching {
                notificationRepository.registerDeviceToken(
                    companyId, userId, token, pushTokenProvider.platform
                )
            }.onSuccess { registeredDeviceKey = key }
        }
    }

    /** Al cerrar sesión: deja de recibir push de esa empresa en este aparato. */
    fun unregisterCurrentDevice(companyId: String) {
        registeredDeviceKey = null
        viewModelScope.launch {
            val token = runCatching { pushTokenProvider.currentToken() }.getOrNull() ?: return@launch
            runCatching { notificationRepository.unregisterDeviceToken(companyId, token) }
        }
    }

    fun clearError() { _uiState.update { it.copy(error = null) } }
}
