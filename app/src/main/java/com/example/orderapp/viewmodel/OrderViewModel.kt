package com.example.orderapp.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.orderapp.model.CatalogErrorKind
import com.example.orderapp.model.CatalogItem
import com.example.orderapp.model.CatalogUiState
import com.example.orderapp.model.ITEM_PRICE
import com.example.orderapp.model.InitialOrders
import com.example.orderapp.model.Order
import com.example.orderapp.model.OrderAction
import com.example.orderapp.model.OrderListUiState
import com.example.orderapp.model.OrderStatus
import com.example.orderapp.model.RETURN_WINDOW_DAYS
import com.example.orderapp.network.CatalogFetchResult
import com.example.orderapp.network.CatalogLoadFailure
import com.example.orderapp.network.CatalogRepository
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

            when (val result = catalogRepository.loadCatalogWithRetry { attempt, isRetrying ->
                if (isRetrying) {
                    _uiState.update { state ->
                        state.copy(
                            catalogState = CatalogUiState.Loading,
                            statusBanner = "Повторная попытка #$attempt..."
                        )
                    }
                }
            }) {
                is CatalogFetchResult.Success -> {
                    cachedCatalog = result.items
                    _uiState.update { state ->
                        state.copy(
                            catalogState = CatalogUiState.Success(
                                items = result.items,
                                fromCache = false
                            ),
                            statusBanner = "Каталог обновлён (${result.items.size} товаров)"
                        )
                    }
                }

                is CatalogFetchResult.Failure -> {
                    val failure = result.failure
                    val bannerText = buildFailureBanner(failure, hasCache = cachedCatalog.isNotEmpty())
                    _uiState.update { state ->
                        val nextCatalogState = if (cachedCatalog.isNotEmpty()) {
                            CatalogUiState.Success(
                                items = cachedCatalog,
                                fromCache = true,
                                warningMessage = bannerText
                            )
                        } else {
                            CatalogUiState.Error(
                                message = failure.message,
                                errorKind = failure.errorKind,
                                attemptsMade = failure.attemptsMade,
                                canRetry = true
                            )
                        }
                        state.copy(
                            catalogState = nextCatalogState,
                            statusBanner = bannerText
                        )
                    }
                }
            }
        }
    }

    private fun buildFailureBanner(
        failure: CatalogLoadFailure,
        hasCache: Boolean
    ): String {
        val reason = when (val kind = failure.errorKind) {
            CatalogErrorKind.Network -> "Нет сети"
            is CatalogErrorKind.Http -> "Ошибка сервера (HTTP ${kind.code})"
            CatalogErrorKind.Serialization -> "Ошибка формата ответа сервера"
            CatalogErrorKind.EmptyData -> "Сервер вернул пустой каталог"
        }
        return if (hasCache) {
            "$reason — используется сохранённый каталог (${cachedCatalog.size} шт.)"
        } else {
            "$reason (попыток: ${failure.attemptsMade})"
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