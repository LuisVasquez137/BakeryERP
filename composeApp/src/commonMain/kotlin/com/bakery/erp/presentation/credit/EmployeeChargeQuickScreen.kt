package com.bakery.erp.presentation.credit

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bakery.erp.model.CreditAccount
import com.bakery.erp.model.Permission
import com.bakery.erp.model.UserRole
import com.bakery.erp.model.hasPermission
import com.bakery.erp.model.showsCreditBalance
import com.bakery.erp.presentation.auth.AuthViewModel
import com.bakery.erp.ui.AdaptiveContainer
import com.bakery.erp.ui.BrandTopAppBar
import com.bakery.erp.ui.LoadingOverlay
import com.bakery.erp.ui.theme.BrandColors
import com.bakery.erp.util.fmtMoney

/**
 * "Apuntar a colaborador" (nov 2026, pedido del dueño): acceso directo para que la encargada le
 * apunte una multa, un vale o un faltante a alguien sin pasar por la ficha del colaborador (a la
 * que normalmente no tiene acceso). Lista con buscador → toque → diálogo. Solo los colaboradores
 * de sus sucursales; quien ve todas las sucursales, ve a todos.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EmployeeChargeQuickScreen(
    onNavigateBack: () -> Unit,
    authViewModel: AuthViewModel,
    viewModel: CreditViewModel
) {
    val state by viewModel.uiState.collectAsState()
    val authState by authViewModel.uiState.collectAsState()
    val user = authState.user
    val companyId = user?.orgId.orEmpty()
    val snackbar = remember { SnackbarHostState() }
    var query by rememberSaveable { mutableStateOf("") }
    var charging by remember { mutableStateOf<CreditAccount?>(null) }

    LaunchedEffect(companyId) { if (companyId.isNotEmpty()) viewModel.load(companyId) }
    LaunchedEffect(state.error) { state.error?.let { snackbar.showSnackbar(it); viewModel.clearError() } }
    LaunchedEffect(state.message) { state.message?.let { snackbar.showSnackbar(it); viewModel.clearMessage() } }

    val seesAll = user == null || user.role == UserRole.OWNER || user.branchIds.isEmpty() ||
        user.hasPermission(Permission.VIEW_ALL_BRANCHES)
    val seesBalances = com.bakery.erp.model.seesEmployeeBalances(user)
    val q = query.trim().lowercase()
    val employees = state.accounts
        .filter { it.isEmployee && it.active }
        .filter { seesAll || state.employeeBranchByAccountId[it.id] in user?.branchIds.orEmpty() }
        .filter { q.isEmpty() || it.name.lowercase().contains(q) }
        .sortedBy { it.name.lowercase() }

    Scaffold(
        topBar = {
            BrandTopAppBar(
                title = { Text("Apuntar a colaborador", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") }
                },
                colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary,
                    navigationIconContentColor = MaterialTheme.colorScheme.onPrimary
                )
            )
        },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { padding ->
        AdaptiveContainer(modifier = Modifier.padding(padding)) {
            Column(Modifier.fillMaxSize()) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Buscar colaborador") },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(16.dp)
                )
                Text(
                    "Toca a la persona para apuntarle una multa, un vale o un faltante. Se le descuenta en la planilla.",
                    style = MaterialTheme.typography.bodySmall, color = BrandColors.MutedSlate,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                when {
                    state.isLoading && state.accounts.isEmpty() ->
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    employees.isEmpty() ->
                        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                            Text(if (q.isEmpty()) "No hay colaboradores." else "Nadie se llama así.",
                                color = BrandColors.MutedSlate)
                        }
                    else -> LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
                        items(employees, key = { it.id }) { acc ->
                            Row(
                                Modifier.fillMaxWidth().clickable(enabled = !state.isSaving) { charging = acc }
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Person, null, tint = BrandColors.Primary)
                                Spacer(Modifier.width(12.dp))
                                Text(acc.name, Modifier.weight(1f), fontWeight = FontWeight.Medium)
                                if (showsCreditBalance(acc, user?.operatorEmployeeId.orEmpty(), seesBalances) &&
                                    acc.balance > 0.005) {
                                    Text("Debe Q ${acc.balance.fmtMoney(2)}",
                                        style = MaterialTheme.typography.labelMedium, color = BrandColors.AccentDeep)
                                }
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    }

    val target = charging
    if (target != null && user != null) {
        EmployeeChargeDialog(
            employeeName = target.name,
            onDismiss = { charging = null },
            onConfirm = { type, amount, reason ->
                viewModel.registerEmployeeCharge(companyId, target, type, amount, reason, user)
                charging = null
            }
        )
    }
    LoadingOverlay(visible = state.isSaving)
}
