package com.example.orderapp

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class OrderViewModel(
    private val catalogRepository: CatalogRepository = CatalogRepository()
) : ViewModel() {

    private var nextNumber: Int = 1054
    private var catalogJob: Job? = null
    private var cachedCatalog: List<CatalogItem> = emptyList()

    private val _uiState = MutableStateFlow(
        OrderListUiState(orders = InitialOrders.seed())
    )
    val uiState: StateFlow<OrderListUiState> = _uiState.asStateFlow()

    init {
        startCatalogLoad(forceRestart = false)
    }

    fun onAction(action: OrderAction) {
        when (action) {
            OrderAction.AddOrder -> addOrder()
            is OrderAction.DeleteOrder -> deleteOrder(action.orderId)
            is OrderAction.AddItem -> updateOrder(action.orderId) { it.addItem() }
            is OrderAction.RemoveItem -> updateOrder(action.orderId) { it.removeItem() }
            is OrderAction.SelectCatalogItem -> applyCatalogProduct(action.orderId, action.item)
            is OrderAction.ToggleAddress -> updateOrder(action.orderId) { it.toggleAddress() }
            is OrderAction.PayOrder -> updateOrder(action.orderId) { it.pay() }
            is OrderAction.ShipOrder -> updateOrder(action.orderId) { it.ship() }
            is OrderAction.DeliverOrder -> updateOrder(action.orderId) { it.deliver() }
            is OrderAction.AdvanceDay -> updateOrder(action.orderId) { it.advanceDay() }
            is OrderAction.ReturnOrder -> updateOrder(action.orderId) { it.returnOrder() }
            is OrderAction.CancelOrder -> updateOrder(action.orderId) { it.cancel() }
            is OrderAction.ResetOrder -> updateOrder(action.orderId) { it.reset() }
            OrderAction.LoadCatalog -> startCatalogLoad(forceRestart = false)
            OrderAction.RetryCatalog -> startCatalogLoad(forceRestart = true)
        }
    }

    private fun startCatalogLoad(forceRestart: Boolean) {
        val currentState = _uiState.value.catalogState
        if (!forceRestart && currentState is CatalogUiState.Loading) {
            return
        }

        catalogJob?.cancel()
        catalogJob = viewModelScope.launch {
            _uiState.update { state ->
                state.copy(
                    catalogState = CatalogUiState.Loading,
                    statusBanner = null
                )
            }

            val result = catalogRepository.loadCatalogWithRetry { attempt, isRetrying ->
                if (isRetrying) {
                    _uiState.update { state ->
                        state.copy(
                            catalogState = CatalogUiState.Loading,
                            statusBanner = "Временный сбой сети — повторная попытка #$attempt..."
                        )
                    }
                }
            }

            result.onSuccess { items ->
                cachedCatalog = items
                _uiState.update { state ->
                    state.copy(
                        catalogState = CatalogUiState.Success(items = items, fromCache = false),
                        statusBanner = "Каталог обновлён (${items.size} товаров)"
                    )
                }
            }.onFailure { error ->
                val message = error.message ?: "Ошибка загрузки каталога"
                _uiState.update { state ->
                    val fallbackState = if (cachedCatalog.isNotEmpty()) {
                        CatalogUiState.Success(items = cachedCatalog, fromCache = true)
                    } else {
                        CatalogUiState.Error(
                            message = message,
                            attemptsMade = 3,
                            canRetry = true
                        )
                    }
                    state.copy(
                        catalogState = fallbackState,
                        statusBanner = if (cachedCatalog.isNotEmpty()) {
                            "Нет сети — используется сохранённый каталог (${cachedCatalog.size} шт.)"
                        } else {
                            message
                        }
                    )
                }
            }
        }
    }

    private fun applyCatalogProduct(orderId: String, item: CatalogItem) {
        updateOrder(orderId) { order ->
            if (!order.canSelectCatalogItem) {
                order
            } else {
                order.applyCatalogItem(item)
            }
        }
        _uiState.update { state ->
            state.copy(statusBanner = "Выбран товар: ${item.title} (${item.priceRub} ₽/шт.)")
        }
    }

    private fun addOrder() {
        val number = nextNumber++
        val defaultCatalogItem = cachedCatalog.firstOrNull()
        val newOrder = Order(
            id = number.toString(),
            title = "Заказ №$number",
            status = OrderStatus.Created,
            items = 2,
            unitPrice = defaultCatalogItem?.priceRub ?: ITEM_PRICE,
            catalogProductTitle = defaultCatalogItem?.title,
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