package com.example.orderapp.its_ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.orderapp.model.CatalogUiState
import com.example.orderapp.model.Order
import com.example.orderapp.model.OrderAction
import com.example.orderapp.model.OrderStatus
import com.example.orderapp.model.OrderSummary
import com.example.orderapp.network.NetworkSimulationMode
import com.example.orderapp.viewmodel.OrderSortOption
import kotlinx.coroutines.delay

private const val STALE_AFTER_MS = 15 * 60 * 1000L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OrderListScreen(
    orders: List<Order>,
    selectedStatusFilter: OrderStatus?,
    selectedSortKey: String,
    simulationModeName: String,
    catalogState: CatalogUiState,
    summary: OrderSummary,
    searchQuery: String,
    onAction: (OrderAction) -> Unit,
    onOpenOrder: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    // Обычное Compose-состояние: текст в поле должен меняться сразу, без задержки поиска
    var searchText by rememberSaveable { mutableStateOf(searchQuery) }

    val selectedSort = OrderSortOption.entries.find { it.key == selectedSortKey }
        ?: OrderSortOption.Newest
    val selectedSimMode = NetworkSimulationMode.entries.find { it.name == simulationModeName }
        ?: NetworkSimulationMode.Normal

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(title = { Text("Заказы") })
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { onAction(OrderAction.AddOrder) }) {
                Text(
                    text = "+",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item(key = "summary_card") {
                SummaryCard(summary)
            }

            item(key = "catalog_status_card") {
                CatalogStatusCard(
                    catalogState = catalogState,
                    selectedSimMode = selectedSimMode,
                    onSelectSimMode = { mode ->
                        onAction(OrderAction.SelectSimulationMode(mode.name))
                    },
                    onRetry = { onAction(OrderAction.RetryCatalog) },
                    onRefresh = { onAction(OrderAction.LoadCatalog) }
                )
            }

            item(key = "filter_sort_card") {
                FilterAndSortCard(
                    selectedStatus = selectedStatusFilter,
                    selectedSort = selectedSort,
                    onSelectStatus = { status ->
                        onAction(OrderAction.SelectStatusFilter(status))
                    },
                    onSelectSort = { sort ->
                        onAction(OrderAction.SelectSortOption(sort.key))
                    }
                )
            }

            item(key = "search_field") {
                OutlinedTextField(
                    value = searchText,
                    onValueChange = {
                        searchText = it
                        onAction(OrderAction.ChangeSearchQuery(it))
                    },
                    label = { Text("Поиск по названию заказа или товара") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            item(key = "list_header") {
                Column {
                    LastSyncText((catalogState as? CatalogUiState.Success)?.lastSyncMillis)
                    if (catalogState is CatalogUiState.Error ||
                        (catalogState as? CatalogUiState.Success)?.warningMessage != null
                    ) {
                        Text(
                            text = "Свежих данных нет",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Text(
                        text = if (orders.isEmpty()) {
                            "Ничего не найдено"
                        } else {
                            "Показано: ${orders.size} из ${summary.orderCount}"
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            items(orders, key = { it.id }) { order ->
                val bgColor = when (order.status) {
                    OrderStatus.Cancelled -> MaterialTheme.colorScheme.errorContainer
                    OrderStatus.Returned -> MaterialTheme.colorScheme.tertiaryContainer
                    OrderStatus.Shipped -> MaterialTheme.colorScheme.secondaryContainer
                    OrderStatus.Delivered -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                    else -> MaterialTheme.colorScheme.surfaceVariant
                }
                val border = when {
                    order.status == OrderStatus.Cancelled -> BorderStroke(1.5.dp, MaterialTheme.colorScheme.error)
                    order.isSpecial -> BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                    else -> null
                }

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenOrder(order.id) },
                    colors = CardDefaults.cardColors(containerColor = bgColor),
                    border = border
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = order.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = buildString {
                                    append("Статус: ${order.status.title}")
                                    order.specialLabel?.let { append(" [$it]") }
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (order.isSpecial) FontWeight.SemiBold else FontWeight.Normal
                            )
                            order.catalogProductTitle?.let { productTitle ->
                                Text(
                                    text = "Товар из каталога: $productTitle (${order.unitPrice} ₽/шт.)",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            Text(
                                text = "Товаров: ${order.items} · Сумма: ${order.total} ₽ · " +
                                        "Адрес: ${if (order.hasAddress) "да" else "нет"} · Оплачено: ${order.paidAmount} ₽" +
                                        if (order.status == OrderStatus.Delivered) " · Дней возврата: ${order.returnDaysLeft}" else "",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        TextButton(onClick = { onAction(OrderAction.DeleteOrder(order.id)) }) {
                            Text("Удалить")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LastSyncText(lastSyncMillis: Long?) {
    // Надпись пересчитывается сама, пока экран открыт
    val now by produceState(System.currentTimeMillis(), lastSyncMillis) {
        while (true) {
            value = System.currentTimeMillis()
            delay(10_000)
        }
    }
    val text = if (lastSyncMillis == null) {
        "Данные с сервера ещё не приходили"
    } else {
        val stale = if (now - lastSyncMillis > STALE_AFTER_MS) " (кэш устарел)" else ""
        "Обновлено: ${formatRelativeTime(lastSyncMillis, now)}$stale"
    }
    Text(text = text, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
}

@Composable
private fun FilterAndSortCard(
    selectedStatus: OrderStatus?,
    selectedSort: OrderSortOption,
    onSelectStatus: (OrderStatus?) -> Unit,
    onSelectSort: (OrderSortOption) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Фильтр по статусу",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = selectedStatus == null,
                    onClick = { onSelectStatus(null) },
                    label = { Text("Все") }
                )
                OrderStatus.entries.forEach { status ->
                    FilterChip(
                        selected = selectedStatus == status,
                        onClick = { onSelectStatus(status) },
                        label = { Text(status.title) }
                    )
                }
            }

            Text(
                text = "Сортировка",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OrderSortOption.entries.forEach { option ->
                    FilterChip(
                        selected = selectedSort == option,
                        onClick = { onSelectSort(option) },
                        label = { Text(option.label) }
                    )
                }
            }
        }
    }
}

@Composable
private fun CatalogStatusCard(
    catalogState: CatalogUiState,
    selectedSimMode: NetworkSimulationMode,
    onSelectSimMode: (NetworkSimulationMode) -> Unit,
    onRetry: () -> Unit,
    onRefresh: () -> Unit
) {
    val containerColor = when (catalogState) {
        is CatalogUiState.Error -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f)
        is CatalogUiState.Success -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        else -> MaterialTheme.colorScheme.surfaceVariant
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = containerColor)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Тестовый режим сети",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                NetworkSimulationMode.entries.forEach { mode ->
                    FilterChip(
                        selected = selectedSimMode == mode,
                        onClick = { onSelectSimMode(mode) },
                        label = { Text(mode.label) }
                    )
                }
            }

            when (catalogState) {
                CatalogUiState.Idle -> {
                    Text(
                        text = "Каталог товаров не загружен",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    OutlinedButton(onClick = onRefresh) {
                        Text("Загрузить каталог")
                    }
                }

                is CatalogUiState.Loading -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(strokeWidth = 2.5.dp)
                        Text(
                            text = if (catalogState.attempt > 1) {
                                "Повторная попытка #${catalogState.attempt}..."
                            } else {
                                "Загрузка каталога товаров с сервера..."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                is CatalogUiState.Success -> {
                    Text(
                        text = if (catalogState.warningMessage != null) {
                            "Каталог из кэша: ${catalogState.items.size} позиций"
                        } else {
                            "Каталог: ${catalogState.items.size} позиций"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    catalogState.warningMessage?.let { warning ->
                        Text(
                            text = "$warning. Показаны сохранённые данные",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    OutlinedButton(onClick = onRefresh, enabled = !catalogState.isRefreshing) {
                        Text(if (catalogState.isRefreshing) "Обновляется..." else "Обновить каталог")
                    }
                }

                is CatalogUiState.Error -> {
                    Text(
                        text = "${catalogState.message} (попыток: ${catalogState.attemptsMade})",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.error
                    )
                    Text(
                        text = "Локальные заказы доступны без сети.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Button(onClick = onRetry) {
                        Text("Повторить")
                    }
                }
            }
        }
    }
}