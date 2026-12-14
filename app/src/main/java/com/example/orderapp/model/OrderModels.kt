package com.example.orderapp.model

const val ITEM_PRICE = 500
const val MIN_ORDER_SUM = 1000
const val MAX_ITEMS = 10
const val RETURN_WINDOW_DAYS = 3

enum class OrderStatus(val title: String) {
    Created("Оформляется"),
    Paid("Оплачен"),
    Shipped("В пути"),
    Delivered("Доставлен"),
    Cancelled("Отменён"),
    Returned("Возвращён")
}

data class Order(
    val id: String,
    val title: String,
    val status: OrderStatus = OrderStatus.Created,
    val items: Int = 2,
    val unitPrice: Int = ITEM_PRICE,
    val catalogProductTitle: String? = null,
    val hasAddress: Boolean = false,
    val paidAmount: Int = 0,
    val returnDaysLeft: Int = RETURN_WINDOW_DAYS,
    val createdAtMillis: Long = System.currentTimeMillis()
) {
    init {
        require(id.isNotBlank()) { "ID заказа не может быть пустым" }
        require(title.isNotBlank()) { "Название заказа не может быть пустым" }
        require(items in 1..MAX_ITEMS) {
            "Количество товаров должно быть от 1 до $MAX_ITEMS, получено: $items"
        }
        require(unitPrice > 0) {
            "Цена товара должна быть положительной, получено: $unitPrice"
        }
        require(paidAmount >= 0) {
            "Оплаченная сумма не может быть отрицательной: $paidAmount"
        }
        require(returnDaysLeft in 0..RETURN_WINDOW_DAYS) {
            "Срок возврата должен быть от 0 до $RETURN_WINDOW_DAYS дней, получено: $returnDaysLeft"
        }
        if (paidAmount > 0) {
            require(status != OrderStatus.Created) {
                "Заказ в статусе '${status.title}' не может иметь оплаченную сумму"
            }
            require(paidAmount >= MIN_ORDER_SUM) {
                "Оплаченная сумма не может быть меньше $MIN_ORDER_SUM ₽"
            }
        }
        if (status == OrderStatus.Paid || status == OrderStatus.Shipped || status == OrderStatus.Delivered) {
            require(hasAddress) {
                "Для статуса '${status.title}' должен быть указан адрес"
            }
            require(paidAmount >= total && paidAmount >= MIN_ORDER_SUM) {
                "Для статуса '${status.title}' сумма оплаты ($paidAmount) должна покрывать заказ ($total)"
            }
        }
        if (status == OrderStatus.Cancelled || status == OrderStatus.Returned) {
            require(paidAmount == 0) {
                "После отмены или возврата оплаченная сумма должна быть равна 0"
            }
        }
    }

    val total: Int get() = items * unitPrice

    val isPaid: Boolean get() = paidAmount >= total && total >= MIN_ORDER_SUM

    val canAddItem: Boolean get() = status == OrderStatus.Created && items < MAX_ITEMS
    val canRemoveItem: Boolean get() = status == OrderStatus.Created && items > 1
    val canSelectCatalogItem: Boolean get() = status == OrderStatus.Created
    val canToggleAddress: Boolean get() = status == OrderStatus.Created
    val canPay: Boolean get() = status == OrderStatus.Created && hasAddress && total >= MIN_ORDER_SUM
    val canShip: Boolean get() = status == OrderStatus.Paid && hasAddress && isPaid
    val canDeliver: Boolean get() = status == OrderStatus.Shipped
    val canAdvanceDay: Boolean get() = status == OrderStatus.Delivered && returnDaysLeft > 0
    val canReturn: Boolean get() = status == OrderStatus.Delivered && returnDaysLeft > 0
    val canCancel: Boolean get() = status == OrderStatus.Created || status == OrderStatus.Paid

    val isSpecial: Boolean
        get() = status == OrderStatus.Cancelled ||
                status == OrderStatus.Returned ||
                status == OrderStatus.Shipped ||
                (status == OrderStatus.Delivered && returnDaysLeft <= 1)

    val specialLabel: String?
        get() = when {
            status == OrderStatus.Cancelled -> "Отменён"
            status == OrderStatus.Returned -> "Возврат"
            status == OrderStatus.Shipped -> "В пути"
            status == OrderStatus.Delivered && returnDaysLeft == 1 -> "Последний день возврата"
            status == OrderStatus.Delivered && returnDaysLeft == 0 -> "Возврат закрыт"
            else -> null
        }

    fun addItem(): Order {
        if (!canAddItem) return this
        return copy(items = items + 1)
    }

    fun removeItem(): Order {
        if (!canRemoveItem) return this
        return copy(items = items - 1)
    }

    fun applyCatalogItem(product: CatalogItem): Order {
        if (!canSelectCatalogItem) return this
        return copy(
            catalogProductTitle = product.title,
            unitPrice = product.priceRub
        )
    }

    fun toggleAddress(): Order {
        if (!canToggleAddress) return this
        return copy(hasAddress = !hasAddress)
    }

    fun pay(): Order {
        if (!canPay) return this
        return copy(
            status = OrderStatus.Paid,
            paidAmount = total
        )
    }

    fun ship(): Order {
        if (!canShip) return this
        return copy(status = OrderStatus.Shipped)
    }

    fun deliver(): Order {
        if (!canDeliver) return this
        return copy(
            status = OrderStatus.Delivered,
            returnDaysLeft = RETURN_WINDOW_DAYS
        )
    }

    fun advanceDay(): Order {
        if (!canAdvanceDay) return this
        return copy(returnDaysLeft = returnDaysLeft - 1)
    }

    fun returnOrder(): Order {
        if (!canReturn) return this
        return copy(
            status = OrderStatus.Returned,
            paidAmount = 0,
            returnDaysLeft = 0
        )
    }

    fun cancel(): Order {
        if (!canCancel) return this
        return copy(
            status = OrderStatus.Cancelled,
            paidAmount = 0
        )
    }

    fun reset(): Order = Order(
        id = id,
        title = title,
        status = OrderStatus.Created,
        items = 2,
        unitPrice = ITEM_PRICE,
        catalogProductTitle = null,
        hasAddress = false,
        paidAmount = 0,
        returnDaysLeft = RETURN_WINDOW_DAYS,
        createdAtMillis = createdAtMillis
    )
}

data class OrderSummary(
    val orderCount: Int = 0,
    val totalSum: Int = 0,
    val paidSum: Int = 0
)

// Поиск по названию заказа и товара; ignoreCase работает и для кириллицы
fun Order.matches(query: String): Boolean {
    val text = query.trim()
    return text.isEmpty() ||
            title.contains(text, ignoreCase = true) ||
            catalogProductTitle?.contains(text, ignoreCase = true) == true
}

data class OrderListUiState(
    val orders: List<Order> = emptyList(),
    val summary: OrderSummary = OrderSummary(),
    val selectedStatusFilter: OrderStatus? = null,
    val selectedSortKey: String = "newest",
    val simulationModeName: String = "Normal",
    val catalogState: CatalogUiState = CatalogUiState.Idle
)

sealed interface OrderDetailState {
    data object Loading : OrderDetailState
    data class Found(val order: Order) : OrderDetailState
    data object NotFound : OrderDetailState
}

sealed interface OrderAction {
    data class ChangeSearchQuery(val query: String) : OrderAction
    data class SelectStatusFilter(val status: OrderStatus?) : OrderAction
    data class SelectSortOption(val sortKey: String) : OrderAction
    data class SelectSimulationMode(val modeName: String) : OrderAction
    data object AddOrder : OrderAction
    data class DeleteOrder(val orderId: String) : OrderAction
    data class AddItem(val orderId: String) : OrderAction
    data class RemoveItem(val orderId: String) : OrderAction
    data class SelectCatalogItem(val orderId: String, val item: CatalogItem) : OrderAction
    data class ToggleAddress(val orderId: String) : OrderAction
    data class PayOrder(val orderId: String) : OrderAction
    data class ShipOrder(val orderId: String) : OrderAction
    data class DeliverOrder(val orderId: String) : OrderAction
    data class AdvanceDay(val orderId: String) : OrderAction
    data class ReturnOrder(val orderId: String) : OrderAction
    data class CancelOrder(val orderId: String) : OrderAction
    data class ResetOrder(val orderId: String) : OrderAction
    data object LoadCatalog : OrderAction
    data object RetryCatalog : OrderAction
}

object InitialOrders {
    fun seed(): List<Order> {
        val base = System.currentTimeMillis() - 100_000L
        return listOf(
            Order("1042", "Заказ №1042", OrderStatus.Created, 2, hasAddress = true, createdAtMillis = base + 1),
            Order("1043", "Заказ №1043", OrderStatus.Created, 1, hasAddress = false, createdAtMillis = base + 2),
            Order("1044", "Заказ №1044", OrderStatus.Paid, 3, hasAddress = true, paidAmount = 1500, createdAtMillis = base + 3),
            Order("1045", "Заказ №1045", OrderStatus.Shipped, 2, hasAddress = true, paidAmount = 1000, createdAtMillis = base + 4),
            Order("1046", "Заказ №1046", OrderStatus.Delivered, 4, hasAddress = true, paidAmount = 2000, returnDaysLeft = 3, createdAtMillis = base + 5),
            Order("1047", "Заказ №1047", OrderStatus.Delivered, 2, hasAddress = true, paidAmount = 1000, returnDaysLeft = 1, createdAtMillis = base + 6),
            Order("1048", "Заказ №1048", OrderStatus.Delivered, 3, hasAddress = true, paidAmount = 1500, returnDaysLeft = 0, createdAtMillis = base + 7),
            Order("1049", "Заказ №1049", OrderStatus.Cancelled, 2, hasAddress = true, paidAmount = 0, createdAtMillis = base + 8),
            Order("1050", "Заказ №1050", OrderStatus.Returned, 2, hasAddress = true, paidAmount = 0, returnDaysLeft = 0, createdAtMillis = base + 9),
            Order("1051", "Заказ №1051", OrderStatus.Created, 5, hasAddress = true, createdAtMillis = base + 10),
            Order("1052", "Заказ №1052", OrderStatus.Paid, 2, hasAddress = true, paidAmount = 1000, createdAtMillis = base + 11),
            Order("1053", "Заказ №1053", OrderStatus.Shipped, 4, hasAddress = true, paidAmount = 2000, createdAtMillis = base + 12)
        )
    }
}