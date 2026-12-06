package com.example.orderapp.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.orderapp.data.local.OrderDao
import com.example.orderapp.data.local.OrderEntity
import com.example.orderapp.data.local.OrderItemEntity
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
import com.example.orderapp.network.CatalogRepository
import com.example.orderapp.network.NetworkSimulationMode
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class OrderSortOption(val key: String, val label: String) {
    Newest("newest", "Сначала новые"),
    PriceDesc("price_desc", "Дороже"),
    Status("status", "По статусу")
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class OrderViewModel @Inject constructor(
    private val orderDao: OrderDao,
    private val catalogRepository: CatalogRepository
) : ViewModel() {

    private var nextNumber: Int = 1054
    private var catalogJob: Job? = null
    private var latestCatalog: List<CatalogItem> = emptyList()

    private val statusFilter = MutableStateFlow<OrderStatus?>(null)
    private val sortOption = MutableStateFlow(OrderSortOption.Newest)
    private val simulationMode = MutableStateFlow(NetworkSimulationMode.Normal)
    private val catalogState = MutableStateFlow<CatalogUiState>(CatalogUiState.Idle)
    private val statusBanner = MutableStateFlow<String?>(null)

    private val _uiState = MutableStateFlow(OrderListUiState())
    val uiState: StateFlow<OrderListUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            if (orderDao.countOrders() == 0) {
                val seeded = InitialOrders.seed()
                orderDao.upsertOrders(seeded.map { it.toEntity() })
                seeded.forEach { order ->
                    orderDao.insertOrderItem(order.toPrimaryItemEntity())
                }
            }

            val cached = orderDao.getCatalogCacheOnce()
            if (cached.isNotEmpty()) {
                latestCatalog = cached.map { CatalogItem(it.id, it.title, it.priceRub) }
                val lastSync = orderDao.getLastCatalogSyncMillis() ?: cached.maxOf { it.cachedAtMillis }
                val isStale = (System.currentTimeMillis() - lastSync) > 15 * 60 * 1000L
                catalogState.value = CatalogUiState.Success(
                    items = latestCatalog,
                    fromCache = true,
                    warningMessage = if (isStale) {
                        "Кэш каталога устарел — обновите при наличии сети"
                    } else {
                        "Загружено из кэша"
                    }
                )
            }

            combine(
                combine(statusFilter, sortOption) { filter, sort -> filter to sort }
                    .flatMapLatest { (filter, sort) ->
                        orderDao.observeFilteredOrders(filter, sort.key)
                    },
                catalogState,
                statusBanner
            ) { entities, catState, banner ->
                OrderListUiState(
                    orders = entities.map { it.toDomain() },
                    catalogState = catState,
                    statusBanner = banner
                )
            }.collect { combinedState ->
                _uiState.value = combinedState
            }
        }

        startCatalogLoad(forceRestart = false)
    }

    fun onAction(action: OrderAction) {
        when (action) {
            is OrderAction.SelectStatusFilter -> setStatusFilter(action.status)
            is OrderAction.SelectSortOption -> {
                val option = OrderSortOption.entries.find { it.key == action.sortKey }
                    ?: OrderSortOption.Newest
                setSortOption(option)
            }
            is OrderAction.SelectSimulationMode -> {
                val mode = NetworkSimulationMode.entries.find { it.name == action.modeName }
                    ?: NetworkSimulationMode.Normal
                setSimulationMode(mode)
            }
            OrderAction.AddOrder -> addOrder()
            is OrderAction.DeleteOrder -> deleteOrder(action.orderId)
            is OrderAction.AddItem -> updateOrder(action.orderId) { it.addItem() }
            is OrderAction.RemoveItem -> updateOrder(action.orderId) { it.removeItem() }
            is OrderAction.SelectCatalogItem -> selectCatalogItem(action.orderId, action.item)
            is OrderAction.ToggleAddress -> updateOrder(action.orderId) { it.toggleAddress() }
            is OrderAction.PayOrder -> updateOrder(action.orderId) { it.pay() }
            is OrderAction.ShipOrder -> updateOrder(action.orderId) { it.ship() }
            is OrderAction.DeliverOrder -> updateOrder(action.orderId) { it.deliver() }
            is OrderAction.AdvanceDay -> updateOrder(action.orderId) { it.advanceDay() }
            is OrderAction.ReturnOrder -> updateOrder(action.orderId) { it.returnOrder() }
            is OrderAction.CancelOrder -> updateOrder(action.orderId) { it.cancel() }
            is OrderAction.ResetOrder -> updateOrder(action.orderId) { it.reset() }
            OrderAction.LoadCatalog -> loadCatalog()
            OrderAction.RetryCatalog -> retryCatalog()
        }
    }

    fun setStatusFilter(status: OrderStatus?) {
        statusFilter.value = status
    }

    fun setSortOption(option: OrderSortOption) {
        sortOption.value = option
    }

    fun setSimulationMode(mode: NetworkSimulationMode) {
        simulationMode.value = mode
        catalogRepository.simulationMode = mode
        statusBanner.value = "Режим сети: ${mode.label}"
    }

    fun loadCatalog() = startCatalogLoad(forceRestart = false)
    fun retryCatalog() = startCatalogLoad(forceRestart = true)

    fun selectCatalogItem(orderId: String, item: CatalogItem) {
        viewModelScope.launch {
            val current = _uiState.value.orders.find { it.id == orderId } ?: return@launch
            if (!current.canSelectCatalogItem) return@launch
            val updated = current.applyCatalogItem(item)
            orderDao.saveOrderWithItem(updated.toEntity(), updated.toPrimaryItemEntity())
            statusBanner.value = "Выбран товар: ${item.title} (${item.priceRub} ₽/шт.)"
        }
    }

    fun addOrder() {
        viewModelScope.launch {
            val number = nextNumber++
            val defaultCatalogItem = latestCatalog.firstOrNull()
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
            orderDao.saveOrderWithItem(newOrder.toEntity(), newOrder.toPrimaryItemEntity())
        }
    }

    fun deleteOrder(orderId: String) {
        viewModelScope.launch {
            orderDao.deleteOrderById(orderId)
        }
    }

    fun updateOrder(orderId: String, transform: (Order) -> Order) {
        viewModelScope.launch {
            val current = _uiState.value.orders.find { it.id == orderId } ?: return@launch
            val updated = transform(current)
            if (updated != current) {
                orderDao.saveOrderWithItem(updated.toEntity(), updated.toPrimaryItemEntity())
            }
        }
    }

    private fun startCatalogLoad(forceRestart: Boolean) {
        if (!forceRestart && catalogState.value is CatalogUiState.Loading) return
        catalogJob?.cancel()
        catalogJob = viewModelScope.launch {
            catalogState.value = CatalogUiState.Loading
            statusBanner.value = null

            when (val result = catalogRepository.loadCatalogWithRetry { attempt, isRetrying ->
                if (isRetrying) {
                    statusBanner.value = "Повторная попытка #$attempt..."
                }
            }) {
                is CatalogFetchResult.Success -> {
                    latestCatalog = result.items
                    catalogState.value = CatalogUiState.Success(
                        items = result.items,
                        fromCache = result.fromCache,
                        warningMessage = result.warningMessage
                    )
                    statusBanner.value = result.warningMessage
                        ?: "Каталог обновлён (${result.items.size} товаров)"
                }

                is CatalogFetchResult.Failure -> {
                    val f = result.failure
                    catalogState.value = CatalogUiState.Error(
                        message = f.message,
                        errorKind = f.errorKind,
                        attemptsMade = f.attemptsMade,
                        canRetry = true
                    )
                    statusBanner.value = "${f.message} (попыток: ${f.attemptsMade})"
                }
            }
        }
    }

    private fun Order.toEntity(): OrderEntity = OrderEntity(
        id = id,
        title = title,
        status = status,
        items = items,
        unitPrice = unitPrice,
        catalogProductTitle = catalogProductTitle,
        hasAddress = hasAddress,
        paidAmount = paidAmount,
        returnDaysLeft = returnDaysLeft
    )

    private fun Order.toPrimaryItemEntity(): OrderItemEntity = OrderItemEntity(
        orderId = id,
        productTitle = catalogProductTitle ?: title,
        quantity = items,
        priceRub = unitPrice
    )

    private fun OrderEntity.toDomain(): Order = Order(
        id = id,
        title = title,
        status = status,
        items = items,
        unitPrice = unitPrice,
        catalogProductTitle = catalogProductTitle,
        hasAddress = hasAddress,
        paidAmount = paidAmount,
        returnDaysLeft = returnDaysLeft
    )
}