package com.example.orderapp

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OrderScreen(
    order: Order?,
    catalogItems: List<CatalogItem> = emptyList(),
    onAction: (OrderAction) -> Unit,
    onNavigateBack: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(order?.title ?: "Заказ не найден") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Text(
                            text = "←",
                            style = MaterialTheme.typography.titleLarge
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        if (order == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Заказ не найден.")
                Button(onClick = onNavigateBack) {
                    Text("Назад")
                }
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (order.isSpecial) {
                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    }
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Статус: ${order.status.title}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Позиция: ${order.catalogProductTitle ?: "Стандартный товар"}"
                    )
                    Text("Товаров: ${order.items} шт. (по ${order.unitPrice} ₽)")
                    Text("Сумма заказа: ${order.total} ₽ (минимум для оплаты: $MIN_ORDER_SUM ₽)")
                    Text("Оплачено: ${order.paidAmount} ₽")
                    Text("Адрес указан: ${if (order.hasAddress) "Да" else "Нет"}")
                    Text("Дней на возврат: ${order.returnDaysLeft}")

                    order.specialLabel?.let { label ->
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = label,
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            if (order.canSelectCatalogItem && catalogItems.isNotEmpty()) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Подставить товар из каталога",
                            style = MaterialTheme.typography.titleMedium
                        )
                        catalogItems.take(5).forEach { item ->
                            OutlinedButton(
                                onClick = { onAction(OrderAction.SelectCatalogItem(order.id, item)) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("${item.title} — ${item.priceRub} ₽")
                            }
                        }
                    }
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Действия", style = MaterialTheme.typography.titleMedium)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onAction(OrderAction.RemoveItem(order.id)) },
                            enabled = order.canRemoveItem,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("- Товар")
                        }
                        OutlinedButton(
                            onClick = { onAction(OrderAction.AddItem(order.id)) },
                            enabled = order.canAddItem,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("+ Товар")
                        }
                    }

                    OutlinedButton(
                        onClick = { onAction(OrderAction.ToggleAddress(order.id)) },
                        enabled = order.canToggleAddress,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (order.hasAddress) "Убрать адрес" else "Указать адрес")
                    }

                    Button(
                        onClick = { onAction(OrderAction.PayOrder(order.id)) },
                        enabled = order.canPay,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Оплатить ${order.total} ₽")
                    }

                    if (order.status == OrderStatus.Created && (!order.hasAddress || order.total < MIN_ORDER_SUM)) {
                        Text(
                            text = if (!order.hasAddress) {
                                "Для оплаты укажите адрес"
                            } else {
                                "Сумма заказа должна быть не менее $MIN_ORDER_SUM ₽"
                            },
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }

                    Button(
                        onClick = { onAction(OrderAction.ShipOrder(order.id)) },
                        enabled = order.canShip,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Отправить")
                    }

                    if (order.status == OrderStatus.Paid && (!order.hasAddress || !order.isPaid)) {
                        Text(
                            text = "Для отправки нужен указанный адрес и подтверждённая оплата",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }

                    Button(
                        onClick = { onAction(OrderAction.DeliverOrder(order.id)) },
                        enabled = order.canDeliver,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Подтвердить получение")
                    }

                    OutlinedButton(
                        onClick = { onAction(OrderAction.AdvanceDay(order.id)) },
                        enabled = order.canAdvanceDay,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Прошёл день")
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onAction(OrderAction.ReturnOrder(order.id)) },
                            enabled = order.canReturn,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Возврат")
                        }
                        OutlinedButton(
                            onClick = { onAction(OrderAction.CancelOrder(order.id)) },
                            enabled = order.canCancel,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Отменить")
                        }
                    }

                    OutlinedButton(
                        onClick = { onAction(OrderAction.ResetOrder(order.id)) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Сбросить")
                    }
                }
            }
        }
    }
}