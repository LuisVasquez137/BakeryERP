package com.bakery.erp.presentation.pos.admin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bakery.erp.domain.POSCategoryRepository
import com.bakery.erp.domain.ProductRepository
import com.bakery.erp.model.groupDisplayName
import com.bakery.erp.domain.RestaurantDishRepository
import com.bakery.erp.model.Product
import com.bakery.erp.model.RestaurantDish
import com.bakery.erp.model.RestaurantDishBread
import com.bakery.erp.model.isIngredientBacked
import com.bakery.erp.model.hasOwnFinishedStock
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RestaurantDishBreadUiState(
    /** Por revisar primero, luego con pan, luego sin pan; dentro, lo más reciente arriba. */
    val dishes: List<RestaurantDish> = emptyList(),
    /** Lo que se puede asignar: productos del mostrador con inventario propio. */
    val products: List<Product> = emptyList(),
    /**
     * Grupos de precio ("Pan Q0.50") que se pueden asignar como "cualquiera": la cocina toma el
     * que haya y el conteo de cierre lo reparte. groupId → nombre.
     */
    val groups: List<Pair<String, String>> = emptyList(),
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val error: String? = null,
    /** Cambia cada vez que se guarda: la pantalla cierra el diálogo al verlo. */
    val savedAt: Long = 0L
)

/** Qué pan del mostrador lleva cada platillo del restaurante. Ver [RestaurantDish]. */
class RestaurantDishBreadViewModel(
    private val repository: RestaurantDishRepository,
    private val productRepository: ProductRepository,
    private val posCategoryRepository: POSCategoryRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(RestaurantDishBreadUiState())
    val uiState: StateFlow<RestaurantDishBreadUiState> = _uiState.asStateFlow()

    fun load(companyId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            runCatching {
                val products = async {
                    productRepository.getProducts(companyId)
                        .filter { it.active && it.hasOwnFinishedStock }
                        .sortedBy { it.name.lowercase() }
                }
                val groups = async {
                    posCategoryRepository.getCategories(companyId)
                        .filter { it.active && it.sellAsGroup }
                        .map { it.id to it.groupDisplayName }
                }
                Triple(sorted(repository.getDishes(companyId)), products.await(), groups.await())
            }.onSuccess { (dishes, products, groups) ->
                _uiState.update { it.copy(isLoading = false, dishes = dishes, products = products, groups = groups) }
            }.onFailure { e -> _uiState.update { it.copy(isLoading = false, error = e.message) } }
        }
    }

    fun save(companyId: String, dish: RestaurantDish, breads: List<RestaurantDishBread>) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, error = null) }
            runCatching {
                repository.setBreads(companyId, dish.externalItemId, breads)
                sorted(repository.getDishes(companyId))
            }.onSuccess { dishes ->
                _uiState.update {
                    it.copy(isSaving = false, dishes = dishes,
                        savedAt = kotlin.time.Clock.System.now().toEpochMilliseconds())
                }
            }.onFailure { e -> _uiState.update { it.copy(isSaving = false, error = e.message ?: "No se pudo guardar") } }
        }
    }

    /** "No lleva pan": queda revisado sin pan, y sale de la lista de pendientes. */
    fun markNoBread(companyId: String, dish: RestaurantDish) = save(companyId, dish, emptyList())

    private fun sorted(dishes: List<RestaurantDish>) =
        dishes.sortedWith(
            compareByDescending<RestaurantDish> { it.needsReview }
                .thenByDescending { it.hasBread }
                .thenByDescending { it.lastSeenAt }
        )

    fun clearError() { _uiState.update { it.copy(error = null) } }
}
