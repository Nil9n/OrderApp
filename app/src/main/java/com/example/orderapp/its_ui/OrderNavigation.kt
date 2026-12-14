package com.example.orderapp.its_ui

import android.util.Log
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import com.example.orderapp.model.OrderDetailState
import com.example.orderapp.network.SYNC_LOG_TAG
import com.example.orderapp.viewmodel.OrderViewModel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.serialization.Serializable

@Serializable
data object OrderListKey : NavKey

@Serializable
data class OrderDetailKey(val orderId: String) : NavKey

@Composable
fun OrderNavigation(
    viewModel: OrderViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val backStack = rememberNavBackStack(OrderListKey)
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(viewModel, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            // collectLatest: новое сообщение сразу заменяет предыдущее
            viewModel.messages.collectLatest { snackbarHostState.showSnackbar(it) }
        }
    }

    fun goBack() {
        if (backStack.size > 1) {
            backStack.removeAt(backStack.lastIndex)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        NavDisplay(
            backStack = backStack,
            onBack = { goBack() },
            entryProvider = entryProvider {
                entry<OrderListKey> {
                    // Расписание живёт, только пока список на экране и приложение не свёрнуто
                    LaunchedEffect(viewModel, lifecycleOwner) {
                        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                            Log.d(SYNC_LOG_TAG, "Список на экране: автообновление включено")
                            try {
                                viewModel.autoRefresh()
                            } finally {
                                Log.d(SYNC_LOG_TAG, "Список скрыт: автообновление остановлено")
                            }
                        }
                    }
                    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
                    OrderListScreen(
                        orders = state.orders,
                        selectedStatusFilter = state.selectedStatusFilter,
                        selectedSortKey = state.selectedSortKey,
                        simulationModeName = state.simulationModeName,
                        catalogState = state.catalogState,
                        summary = state.summary,
                        searchQuery = searchQuery,
                        onAction = viewModel::onAction,
                        onOpenOrder = { orderId ->
                            backStack.add(OrderDetailKey(orderId))
                        }
                    )
                }
                entry<OrderDetailKey> { key ->
                    val detailFlow = remember(key.orderId) { viewModel.observeOrder(key.orderId) }
                    val detailState by detailFlow
                        .collectAsStateWithLifecycle(initialValue = OrderDetailState.Loading)
                    OrderScreen(
                        detailState = detailState,
                        summary = state.summary,
                        catalogState = state.catalogState,
                        onAction = viewModel::onAction,
                        onNavigateBack = { goBack() }
                    )
                }
            }
        )
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 88.dp)
        )
    }
}
