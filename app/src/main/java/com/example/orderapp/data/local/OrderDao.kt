package com.example.orderapp.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.example.orderapp.model.OrderStatus
import com.example.orderapp.model.OrderSummary
import kotlinx.coroutines.flow.Flow

@Dao
interface OrderDao {

    @Query(
        """
        SELECT * FROM orders
        WHERE (:status IS NULL OR status = :status)
        ORDER BY
            CASE WHEN :sortBy = 'price_desc' THEN (items * unitPrice) END DESC,
            CASE WHEN :sortBy = 'status' THEN status END ASC,
            createdAtMillis DESC,
            id DESC
        """
    )
    fun observeFilteredOrders(
        status: OrderStatus?,
        sortBy: String
    ): Flow<List<OrderEntity>>

    @Query("SELECT * FROM orders WHERE id = :orderId LIMIT 1")
    fun observeOrderById(orderId: String): Flow<OrderEntity?>

    @Query("SELECT MAX(CAST(id AS INTEGER)) FROM orders")
    suspend fun getMaxOrderNumber(): Int?

    @Query("SELECT COUNT(*) FROM orders")
    suspend fun countOrders(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOrder(order: OrderEntity)

    // Для новых заказов: при совпадении ID будет ошибка, а не тихая перезапись
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertOrder(order: OrderEntity)

    @Query("DELETE FROM orders WHERE id = :orderId")
    suspend fun deleteOrderById(orderId: String)

    @Insert
    suspend fun insertOrderItem(item: OrderItemEntity)

    @Query("DELETE FROM order_items WHERE orderId = :orderId")
    suspend fun deleteItemsForOrder(orderId: String)

    @Transaction
    suspend fun saveOrderWithItem(
        order: OrderEntity,
        item: OrderItemEntity
    ) {
        upsertOrder(order)
        deleteItemsForOrder(order.id)
        insertOrderItem(item)
    }

    @Query("SELECT * FROM catalog_cache ORDER BY id ASC")
    fun observeCatalogCache(): Flow<List<CatalogCacheEntity>>

    @Query("SELECT * FROM catalog_cache ORDER BY id ASC")
    suspend fun getCatalogCacheOnce(): List<CatalogCacheEntity>

    // Время последнего успешного ответа сервера, переживает перезапуск приложения
    @Query("SELECT MAX(cachedAtMillis) FROM catalog_cache")
    fun observeLastCatalogSyncMillis(): Flow<Long?>

    @Query(
        """
        SELECT COUNT(*) AS orderCount,
               COALESCE(SUM(items * unitPrice), 0) AS totalSum,
               COALESCE(SUM(paidAmount), 0) AS paidSum
        FROM orders
        """
    )
    fun observeSummary(): Flow<OrderSummary>

    @Query("DELETE FROM catalog_cache")
    suspend fun clearCatalogCache()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCatalogCache(items: List<CatalogCacheEntity>)

    @Transaction
    suspend fun replaceCatalogCache(items: List<CatalogCacheEntity>) {
        clearCatalogCache()
        insertCatalogCache(items)
    }
}