package com.bakery.erp.presentation.credit

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.bakery.erp.presentation.auth.AuthViewModel
import com.bakery.erp.ui.AdaptiveContainer
import com.bakery.erp.ui.BrandTopAppBar
import com.bakery.erp.ui.theme.BrandColors

/**
 * "Mi cuenta": lo que debe en la tienda quien entró (con su PIN o con su usuario), y nada de
 * nadie más. Solo lectura: los pagos se hacen en la caja o con administración. Es el mismo
 * [CreditAccountPanel] de la ficha, sin acciones.
 */
@Composable
fun MyCreditAccountScreen(
    onNavigateBack: () -> Unit,
    authViewModel: AuthViewModel,
    viewModel: CreditViewModel
) {
    val state by viewModel.uiState.collectAsState()
    val authState by authViewModel.uiState.collectAsState()
    val user = authState.user
    val companyId = user?.orgId.orEmpty()
    val snackbar = remember { SnackbarHostState() }

    // Con la persona como llave: en un equipo de sucursal otra puede entrar con su PIN.
    LaunchedEffect(companyId, user?.id, user?.operatorEmployeeId) {
        if (companyId.isNotEmpty() && user != null) viewModel.loadMyAccount(companyId, user)
    }
    LaunchedEffect(state.error) { state.error?.let { snackbar.showSnackbar(it); viewModel.clearError() } }

    // El ViewModel es compartido: solo se muestra la cuenta si es la de esta persona.
    val account = state.selected?.takeIf {
        it.isEmployee && state.myEmployeeId.isNotEmpty() && it.employeeId == state.myEmployeeId
    }

    Scaffold(
        topBar = {
            BrandTopAppBar(
                title = { Text("Mi cuenta", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { padding ->
        if (account == null) {
            Box(Modifier.fillMaxSize().padding(padding).padding(24.dp), contentAlignment = Alignment.Center) {
                when {
                    state.myEmployeeId == MY_ACCOUNT_NO_PROFILE -> Text(
                        "Tu usuario no tiene ficha de colaborador, así que no hay cuenta que mostrar.",
                        textAlign = TextAlign.Center, color = BrandColors.MutedSlate,
                        style = MaterialTheme.typography.bodyLarge
                    )
                    else -> CircularProgressIndicator()
                }
            }
            return@Scaffold
        }
        AdaptiveContainer(modifier = Modifier.padding(padding)) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                CreditAccountPanel(
                    account = account,
                    movements = state.movements,
                    canManage = false,
                    isSaving = false,
                    companyId = companyId,
                    user = user,
                    viewModel = viewModel
                )
            }
        }
    }
}
