package com.example.orderapp.data.local

import com.example.orderapp.model.CatalogItem
import com.example.orderapp.model.Order

fun Order.toEntity(): OrderEntity = OrderEntity(
    id = id,
    title = title,
    status = status,
    items = items,
    unitPrice = unitPrice,
    catalogProductTitle = catalogProductTitle,
    hasAddress = hasAddress,
    paidAmount = paidAmount,
    returnDaysLeft = returnDaysLeft,
    createdAtMillis = createdAtMillis
)

fun Order.toPrimaryItemEntity(): OrderItemEntity = OrderItemEntity(
    orderId = id,
    productTitle = catalogProductTitle ?: title,
    quantity = items,
    priceRub = unitPrice
)

fun OrderEntity.toDomain(): Order = Order(
    id = id,
    title = title,
    status = status,
    items = items,
    unitPrice = unitPrice,
    catalogProductTitle = catalogProductTitle,
    hasAddress = hasAddress,
    paidAmount = paidAmount,
    returnDaysLeft = returnDaysLeft,
    createdAtMillis = createdAtMillis
)

fun CatalogCacheEntity.toDomain(): CatalogItem = CatalogItem(id, title, priceRub)
