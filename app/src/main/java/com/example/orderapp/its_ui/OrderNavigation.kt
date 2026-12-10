package com.example.orderapp.its_ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import com.example.orderapp.model.CatalogUiState
import com.example.orderapp.viewmodel.OrderViewModel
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

    NavDisplay(
        backStack = backStack,
        onBack = {
            if (backStack.size > 1) {
                backStack.removeAt(backStack.lastIndex)
            }
        },
        entryProvider = entryProvider {
            entry<OrderListKey> {
                OrderListScreen(
                    orders = state.orders,
                    selectedStatusFilter = state.selectedStatusFilter,
                    selectedSortKey = state.selectedSortKey,
                    simulationModeName = state.simulationModeName,
                    catalogState = state.catalogState,
                    statusBanner = state.statusBanner,
                    onAction = viewModel::onAction,
                    onOpenOrder = { orderId ->
                        backStack.add(OrderDetailKey(orderId))
                    }
                )
            }
            entry<OrderDetailKey> { key ->
                val selectedOrder by viewModel
                    .observeOrder(key.orderId)
                    .collectAsStateWithLifecycle(initialValue = state.orders.find { it.id == key.orderId })
                val catalogItems = (state.catalogState as? CatalogUiState.Success)?.items.orEmpty()
                OrderScreen(
                    order = selectedOrder,
                    catalogState = state.catalogState,
                    catalogItems = catalogItems,
                    statusBanner = state.statusBanner,
                    onAction = viewModel::onAction,
                    onNavigateBack = {
                        if (backStack.size > 1) {
                            backStack.removeAt(backStack.lastIndex)
                        }
                    }
                )
            }
        }
    )
}