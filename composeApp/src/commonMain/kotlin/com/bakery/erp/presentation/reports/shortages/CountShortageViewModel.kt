package com.bakery.erp.presentation.reports.shortages

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bakery.erp.domain.BreadCountRepository
import com.bakery.erp.domain.report.CountShortageReport
import com.bakery.erp.domain.report.buildCountShortageReport
import com.bakery.erp.model.BreadCount
import com.bakery.erp.model.BreadCountLine
import kotlin.time.Clock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

data class CountShortageUiState(
    val year: Int = 0,
    val month: Int = 0,
    /** null = todas. */
    val branchId: String? = null,
    /** Sucursales que aparecen en los conteos del mes (id → nombre). */
    val branches: List<Pair<String, String>> = emptyList(),
    val report: CountShortageReport = CountShortageReport(),
    val isLoading: Boolean = false,
    val error: String? = null
)

/** Reporte "Faltantes del conteo": un mes, todas las sucursales o una. */
class CountShortageViewModel(
    private val repo: BreadCountRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(CountShortageUiState())
    val uiState: StateFlow<CountShortageUiState> = _uiState.asStateFlow()

    private var monthData: List<Pair<BreadCount, List<BreadCountLine>>> = emptyList()
    private var companyId: String = ""

    init {
        val today = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date
        _uiState.update { it.copy(year = today.year, month = today.monthNumber) }
    }

    fun load(companyId: String) {
        this.companyId = companyId
        reload()
    }

    fun shiftMonth(delta: Int) {
        val s = _uiState.value
        val idx = s.year * 12 + (s.month - 1) + delta
        _uiState.update { it.copy(year = idx / 12, month = idx % 12 + 1) }
        reload()
    }

    fun selectBranch(branchId: String?) {
        _uiState.update { it.copy(branchId = branchId) }
        rebuild()
    }

    private fun reload() {
        if (companyId.isEmpty()) return
        val s = _uiState.value
        // countDate es yyyy-MM-dd y se compara como texto: "-31" cubre cualquier fin de mes.
        val ym = "${s.year.toString().padStart(4, '0')}-${s.month.toString().padStart(2, '0')}"
        _uiState.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            runCatching { repo.getClosedCountsWithLines(companyId, "$ym-01", "$ym-31") }
                .onSuccess { data ->
                    monthData = data
                    val branches = data.map { it.first.branchId to it.first.branchName }
                        .distinctBy { it.first }.sortedBy { it.second }
                    _uiState.update { it.copy(isLoading = false, branches = branches) }
                    rebuild()
                }
                .onFailure { e -> _uiState.update { it.copy(isLoading = false, error = e.message) } }
        }
    }

    private fun rebuild() {
        val branchId = _uiState.value.branchId
        val data = if (branchId == null) monthData else monthData.filter { it.first.branchId == branchId }
        _uiState.update { it.copy(report = buildCountShortageReport(data)) }
    }

    fun clearError() { _uiState.update { it.copy(error = null) } }
}
