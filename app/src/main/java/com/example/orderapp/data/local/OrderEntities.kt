package com.example.orderapp.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.orderapp.model.OrderStatus

@Entity(tableName = "orders")
data class OrderEntity(
    @PrimaryKey val id: String,
    val title: String,
    val status: OrderStatus,
    val items: Int,
    val unitPrice: Int,
    val catalogProductTitle: String?,
    val hasAddress: Boolean,
    val paidAmount: Int,
    val returnDaysLeft: Int,
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "order_items",
    foreignKeys = [
        ForeignKey(
            entity = OrderEntity::class,
            parentColumns = ["id"],
            childColumns = ["orderId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("orderId")]
)
data class OrderItemEntity(
    @PrimaryKey(autoGenerate = true) val itemId: Long = 0,
    val orderId: String,
    val productTitle: String,
    val quantity: Int,
    val priceRub: Int
)

@Entity(tableName = "catalog_cache")
data class CatalogCacheEntity(
    @PrimaryKey val id: Int,
    val title: String,
    val priceRub: Int,
    val cachedAtMillis: Long
)