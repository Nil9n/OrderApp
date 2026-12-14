package com.example.orderapp.viewmodel

import android.content.Context
import android.os.SystemClock
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.example.orderapp.data.local.OrderDao
import com.example.orderapp.data.local.OrderDatabase
import com.example.orderapp.data.local.toDomain
import com.example.orderapp.data.local.toEntity
import com.example.orderapp.data.local.toPrimaryItemEntity
import com.example.orderapp.model.CatalogItem
import com.example.orderapp.model.CatalogUiState
import com.example.orderapp.model.ITEM_PRICE
import com.example.orderapp.model.InitialOrders
import com.example.orderapp.model.Order
import com.example.orderapp.model.OrderAction
import com.example.orderapp.model.OrderDetailState
import com.example.orderapp.model.OrderListUiState
import com.example.orderapp.model.OrderStatus
import com.example.orderapp.model.RETURN_WINDOW_DAYS
import com.example.orderapp.model.matches
import com.example.orderapp.network.CatalogFetchResult
import com.example.orderapp.network.CatalogLoadFailure
import com.example.orderapp.network.CatalogRepository
import com.example.orderapp.network.NetworkSimulationMode
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class OrderSortOption(val key: String, val label: String) {
    Newest("newest", "Сначала новые"),
    PriceDesc("price_desc", "Дороже"),
    Status("status", "По статусу")
}

private const val LAST_SEEDED_NUMBER = 1053
private const val SEARCH_DEBOUNCE_MS = 300L
private const val REFRESH_INTERVAL_MS = 60_000L
private const val KEY_QUERY = "query"
private const val KEY_STATUS = "status"
private const val KEY_SORT = "sort"

// Ход синхронизации: это не копия данных из базы, а состояние самого запроса
private data class SyncStatus(
    val isRunning: Boolean = false,
    val attempt: Int = 1,
    val failure: CatalogLoadFailure? = null
)

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@HiltViewModel
class OrderViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val savedState: SavedStateHandle,
    private val database: OrderDatabase,
    private val orderDao: OrderDao,
    private val catalogRepository: CatalogRepository
) : ViewModel() {

    private val prefs = appContext.getSharedPreferences("order_prefs", Context.MODE_PRIVATE)

    // Выбор пользователя: переживает поворот, переходы и пересоздание процесса
    val searchQuery: StateFlow<String> = savedState.getStateFlow(KEY_QUERY, "")
    private val statusName: StateFlow<String?> = savedState.getStateFlow<String?>(KEY_STATUS, null)
    private val sortKey: StateFlow<String> = savedState.getStateFlow(KEY_SORT, OrderSortOption.Newest.key)

    private val simulationMode = MutableStateFlow(catalogRepository.simulationMode)
    private val syncStatus = MutableStateFlow(SyncStatus())

    // Сообщение из Channel получают ровно один раз, поворот его не повторяет
    private val messageChannel = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = messageChannel.receiveAsFlow()

    private var refreshJob: Job? = null
    private var lastAttemptAt: Long? = null

    private val seedJob: Job = viewModelScope.launch { seedIfNeeded() }

    private val visibleOrders: Flow<List<Order>> = combine(
        searchQuery
            .debounce { if (it.isBlank()) 0L else SEARCH_DEBOUNCE_MS }
            .distinctUntilChanged(),
        statusName,
        sortKey
    ) { query, status, sort -> Triple(query, status, sort) }
        .flatMapLatest { (query, status, sort) ->
            orderDao.observeFilteredOrders(status?.let { OrderStatus.valueOf(it) }, sort)
                .map { entities -> entities.map { it.toDomain() }.filter { it.matches(query) } }
        }

    private val catalog: Flow<CatalogUiState> = combine(
        orderDao.observeCatalogCache(),
        orderDao.observeLastCatalogSyncMillis(),
        syncStatus
    ) { cached, lastSync, sync ->
        val failure = sync.failure
        when {
            cached.isNotEmpty() -> CatalogUiState.Success(
                items = cached.map { it.toDomain() },
                lastSyncMillis = lastSync,
                isRefreshing = sync.isRunning,
                warningMessage = failure?.message
            )
            sync.isRunning -> CatalogUiState.Loading(sync.attempt)
            failure != null -> CatalogUiState.Error(failure.message, failure.errorKind, failure.attemptsMade)
            else -> CatalogUiState.Idle
        }
    }

    val uiState: StateFlow<OrderListUiState> = combine(
        visibleOrders,
        orderDao.observeSummary(),
        catalog,
        combine(statusName, sortKey, simulationMode) { status, sort, mode -> Triple(status, sort, mode) }
    ) { orders, summary, catalogState, (status, sort, mode) ->
        OrderListUiState(
            orders = orders,
            summary = summary,
            selectedStatusFilter = status?.let { OrderStatus.valueOf(it) },
            selectedSortKey = sort,
            simulationModeName = mode.name,
            catalogState = catalogState
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), OrderListUiState())

    fun observeOrder(orderId: String): Flow<OrderDetailState> =
        orderDao.observeOrderById(orderId).map { entity ->
            if (entity == null) OrderDetailState.NotFound else OrderDetailState.Found(entity.toDomain())
        }

    // Вызывается, пока список на экране; отмена корутины останавливает расписание
    suspend fun autoRefresh() {
        while (true) {
            val wait = lastAttemptAt?.let { it + REFRESH_INTERVAL_MS - SystemClock.elapsedRealtime() } ?: 0L
            if (wait > 0) {
                delay(wait)
                // За время ожидания могли обновить вручную: тогда ждём заново
                if (SystemClock.elapsedRealtime() - (lastAttemptAt ?: 0L) < REFRESH_INTERVAL_MS) continue
            }
            refresh(force = false, byUser = false).join()
        }
    }

    fun onAction(action: OrderAction) {
        when (action) {
            is OrderAction.ChangeSearchQuery -> savedState[KEY_QUERY] = action.query
            is OrderAction.SelectStatusFilter -> savedState[KEY_STATUS] = action.status?.name
            is OrderAction.SelectSortOption -> savedState[KEY_SORT] = action.sortKey
            is OrderAction.SelectSimulationMode -> {
                val mode = NetworkSimulationMode.entries.find { it.name == action.modeName }
                    ?: NetworkSimulationMode.Normal
                catalogRepository.simulationMode = mode
                simulationMode.value = mode
            }
            OrderAction.AddOrder -> addOrder()
            is OrderAction.DeleteOrder -> deleteOrder(action.orderId)
            is OrderAction.AddItem -> updateOrder(action.orderId, "Товар добавлен") { it.addItem() }
            is OrderAction.RemoveItem -> updateOrder(action.orderId, "Товар убран") { it.removeItem() }
            is OrderAction.SelectCatalogItem -> selectCatalogItem(action.orderId, action.item)
            is OrderAction.ToggleAddress -> updateOrder(action.orderId, "Адрес изменён") { it.toggleAddress() }
            is OrderAction.PayOrder -> updateOrder(action.orderId, "Заказ оплачен") { it.pay() }
            is OrderAction.ShipOrder -> updateOrder(action.orderId, "Заказ отправлен") { it.ship() }
            is OrderAction.DeliverOrder -> updateOrder(action.orderId, "Получение подтверждено") { it.deliver() }
            is OrderAction.AdvanceDay -> updateOrder(action.orderId, "Прошёл один день") { it.advanceDay() }
            is OrderAction.ReturnOrder -> updateOrder(action.orderId, "Возврат оформлен") { it.returnOrder() }
            is OrderAction.CancelOrder -> updateOrder(action.orderId, "Заказ отменён") { it.cancel() }
            is OrderAction.ResetOrder -> updateOrder(action.orderId, "Заказ сброшен") { it.reset() }
            OrderAction.LoadCatalog -> refresh(force = false, byUser = true)
            OrderAction.RetryCatalog -> refresh(force = true, byUser = true)
        }
    }

    private fun refresh(force: Boolean, byUser: Boolean): Job {
        refreshJob?.let { if (!force && it.isActive) return it }
        refreshJob?.cancel()
        lastAttemptAt = SystemClock.elapsedRealtime()
        return viewModelScope.launch {
            // Прошлую ошибку не стираем, пока не получим новый результат
            syncStatus.value = syncStatus.value.copy(isRunning = true, attempt = 1)
            val result = catalogRepository.refreshCatalog { attempt ->
                syncStatus.value = syncStatus.value.copy(attempt = attempt)
            }
            val failure = (result as? CatalogFetchResult.Failure)?.failure
            syncStatus.value = SyncStatus(failure = failure)
            if (byUser) {
                messageChannel.send(
                    when (result) {
                        is CatalogFetchResult.Success -> "Каталог обновлён (${result.itemCount} товаров)"
                        is CatalogFetchResult.Failure -> "Не удалось обновить каталог"
                    }
                )
            }
        }.also { refreshJob = it }
    }

    // Все заказы и их позиции записываются одной транзакцией: либо всё, либо ничего
    private suspend fun seedIfNeeded() {
        if (prefs.getBoolean("initial_seeded", false)) return
        database.withTransaction {
            if (orderDao.countOrders() == 0) {
                InitialOrders.seed().forEach { order ->
                    orderDao.saveOrderWithItem(order.toEntity(), order.toPrimaryItemEntity())
                }
            }
        }
        prefs.edit().putBoolean("initial_seeded", true).apply()
    }

    private fun addOrder() {
        viewModelScope.launch {
            seedJob.join()
            // Номер выбирается и занимается внутри одной транзакции
            val number = database.withTransaction {
                val number = maxOf(orderDao.getMaxOrderNumber() ?: 0, LAST_SEEDED_NUMBER) + 1
                val product = orderDao.getCatalogCacheOnce().firstOrNull()
                val newOrder = Order(
                    id = number.toString(),
                    title = "Заказ №$number",
                    status = OrderStatus.Created,
                    items = 2,
                    unitPrice = product?.priceRub ?: ITEM_PRICE,
                    catalogProductTitle = product?.title,
                    hasAddress = false,
                    paidAmount = 0,
                    returnDaysLeft = RETURN_WINDOW_DAYS,
                    createdAtMillis = System.currentTimeMillis()
                )
                orderDao.insertOrder(newOrder.toEntity())
                orderDao.insertOrderItem(newOrder.toPrimaryItemEntity())
                number
            }
            messageChannel.send("Заказ №$number создан")
        }
    }

    private fun deleteOrder(orderId: String) {
        viewModelScope.launch {
            orderDao.deleteOrderById(orderId)
            messageChannel.send("Заказ №$orderId удалён")
        }
    }

    private fun selectCatalogItem(orderId: String, item: CatalogItem) {
        updateOrder(orderId, "Выбран товар: ${item.title}") { it.applyCatalogItem(item) }
    }

    // Чтение и запись в одной транзакции: следующее нажатие увидит уже изменённый заказ
    private fun updateOrder(orderId: String, message: String, transform: (Order) -> Order) {
        viewModelScope.launch {
            val changed = database.withTransaction {
                val current = orderDao.observeOrderById(orderId).firstOrNull()?.toDomain()
                    ?: return@withTransaction false
                val updated = transform(current).copy(createdAtMillis = current.createdAtMillis)
                if (updated != current) {
                    orderDao.saveOrderWithItem(updated.toEntity(), updated.toPrimaryItemEntity())
                }
                updated != current
            }
            if (changed) messageChannel.send(message)
        }
    }
}
