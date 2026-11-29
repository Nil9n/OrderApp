package com.example.orderapp

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class OrderViewModel : ViewModel() {

    private var nextNumber: Int = 1054

    private val _uiState = MutableStateFlow(
        OrderListUiState(orders = InitialOrders.seed())
    )
    val uiState: StateFlow<OrderListUiState> = _uiState.asStateFlow()

    fun onAction(action: OrderAction) {
        when (action) {
            OrderAction.AddOrder -> addOrder()
            is OrderAction.DeleteOrder -> deleteOrder(action.orderId)
            is OrderAction.AddItem -> updateOrder(action.orderId) { it.addItem() }
            is OrderAction.RemoveItem -> updateOrder(action.orderId) { it.removeItem() }
            is OrderAction.ToggleAddress -> updateOrder(action.orderId) { it.toggleAddress() }
            is OrderAction.PayOrder -> updateOrder(action.orderId) { it.pay() }
            is OrderAction.ShipOrder -> updateOrder(action.orderId) { it.ship() }
            is OrderAction.DeliverOrder -> updateOrder(action.orderId) { it.deliver() }
            is OrderAction.AdvanceDay -> updateOrder(action.orderId) { it.advanceDay() }
            is OrderAction.ReturnOrder -> updateOrder(action.orderId) { it.returnOrder() }
            is OrderAction.CancelOrder -> updateOrder(action.orderId) { it.cancel() }
            is OrderAction.ResetOrder -> updateOrder(action.orderId) { it.reset() }
        }
    }

    private fun addOrder() {
        val number = nextNumber++
        val newOrder = Order(
            id = number.toString(),
            title = "Заказ №$number",
            status = OrderStatus.Created,
            items = 2,
            hasAddress = false,
            paidAmount = 0,
            returnDaysLeft = RETURN_WINDOW_DAYS
        )
        _uiState.update { state ->
            state.copy(orders = listOf(newOrder) + state.orders)
        }
    }

    private fun deleteOrder(orderId: String) {
        _uiState.update { state ->
            state.copy(orders = state.orders.filterNot { it.id == orderId })
        }
    }

    private fun updateOrder(orderId: String, transform: (Order) -> Order) {
        _uiState.update { state ->
            state.copy(
                orders = state.orders.map { order ->
                    if (order.id == orderId) transform(order) else order
                }
            )
        }
    }
}